package com.example.mail.service;

import com.example.mail.entity.*;
import com.example.mail.enums.DeliveryStatus;
import com.example.mail.enums.RestrictionReason;
import com.example.mail.enums.RestrictionType;
import com.example.mail.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;

/**
 * Handles SES event-destination notifications (Bounce, Complaint, Delivery, Reject).
 * Whole event is processed in ONE transaction, so a failure rolls everything back
 * and SNS retries the delivery.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SesEventProcessingService {

    private static final Set<DeliveryStatus> FINAL_BAD_STATES =
            Set.of(DeliveryStatus.PERMANENT_BOUNCE,
                    DeliveryStatus.COMPLAINED,
                    DeliveryStatus.REJECTED);

    /** Thrown when the event arrived before our Mail row was committed. SNS should retry. */
    public static class SesEventNotReadyException extends RuntimeException {
        public SesEventNotReadyException(String msg) { super(msg); }
    }

    private final ObjectMapper objectMapper;
    private final SesEventRepository sesEventRepository;
    private final MailRepository mailRepository;
    private final MailDeliveryRepository mailDeliveryRepository;
    private final RecipientRestrictionRepository recipientRestrictionRepository;
    private final UserAbuseProfileRepository abuseProfileRepository;
    private final AbuseEvaluationService abuseEvaluationService;

    @Transactional
    public void process(String snsMessageId, String message) {

        // Idempotency: SNS can deliver the same message more than once.
        if (sesEventRepository.existsBySnsMessageId(snsMessageId)) {
            return;
        }

        JsonNode root = objectMapper.readTree(message);

        // Event destinations use "eventType", identity notifications use "notificationType".
        String eventType = text(root, "eventType");
        if (eventType.isBlank()) {
            eventType = text(root, "notificationType");
        }

        String sesMessageId = text(root.path("mail"), "messageId");
        Instant now = Instant.now();

        Mail mail = null;
        boolean handled = Set.of("Bounce", "Complaint", "Delivery", "DeliveryDelay", "Reject")
                .contains(eventType);

        if (handled) {
            mail = mailRepository.findBySesOutboundMessageId(sesMessageId)
                    .orElseThrow(() -> new SesEventNotReadyException(
                            "No mail for SES message " + sesMessageId));
        }

        String firstRecipient = null;

        switch (eventType) {
            case "Bounce" -> firstRecipient = handleBounce(mail, root.path("bounce"), now);
            case "Complaint" -> firstRecipient = handleComplaint(mail, root.path("complaint"), now);
            case "Delivery" -> firstRecipient = handleDelivery(mail, root.path("delivery"));
            case "DeliveryDelay" -> firstRecipient = handleDelay(mail, root.path("deliveryDelay"), now);
            case "Reject" -> handleReject(mail, root.path("reject"), now);
            default -> log.debug("Ignoring SES event type {}", eventType);
        }

        // Audit log of every raw event.
        sesEventRepository.save(
                SesEvent.builder()
                        .snsMessageId(snsMessageId)
                        .sesMessageId(sesMessageId)
                        .recipientEmail(firstRecipient)
                        .eventType(eventType)
                        .eventTimestamp(now)
                        .eventPayload(message)
                        .receivedAt(now)
                        .build()
        );
    }

    // ---------------------------------------------------------------- Bounce

    private String handleBounce(Mail mail, JsonNode bounce, Instant now) {

        String bounceType = text(bounce, "bounceType");       // Permanent | Transient | Undetermined
        String bounceSubType = text(bounce, "bounceSubType"); // General, NoEmail, MailboxFull, ...
        boolean permanent = "Permanent".equalsIgnoreCase(bounceType);

        long count = 0;
        String first = null;

        for (JsonNode r : bounce.path("bouncedRecipients")) {

            String email = normalize(text(r, "emailAddress"));
            if (email.isBlank()) continue;
            if (first == null) first = email;
            count++;

            updateDelivery(mail, email,
                    permanent ? DeliveryStatus.PERMANENT_BOUNCE : DeliveryStatus.TRANSIENT_BOUNCE,
                    bounceType, bounceSubType, text(r, "diagnosticCode"), null, now);

            // Only hard bounces block the address. Transient bounces (mailbox full,
            // message too large, ...) are recorded but never block anyone.
            if (permanent) {
                restrictRecipient(email, RestrictionType.PERMANENT,
                        RestrictionReason.HARD_BOUNCE, null, now);
            }
        }

        if (count > 0) {
            final long n = count;
            updateProfile(mail, now, p -> {
                if (permanent) p.setPermanentBounces(p.getPermanentBounces() + n);
                else p.setTransientBounces(p.getTransientBounces() + n);
            });
        }

        return first;
    }

    // ------------------------------------------------------------- Complaint

    private String handleComplaint(Mail mail, JsonNode complaint, Instant now) {

        String feedbackType = text(complaint, "complaintFeedbackType");

        long count = 0;
        String first = null;

        for (JsonNode r : complaint.path("complainedRecipients")) {

            String email = normalize(text(r, "emailAddress"));
            if (email.isBlank()) continue;
            if (first == null) first = email;
            count++;

            updateDelivery(mail, email, DeliveryStatus.COMPLAINED,
                    null, null, feedbackType, null, now);

            // Never email someone who marked us as spam.
            restrictRecipient(email, RestrictionType.PERMANENT,
                    RestrictionReason.COMPLAINT, null, now);
        }

        if (count > 0) {
            final long n = count;
            updateProfile(mail, now, p -> {
                p.setComplaintsReceived(p.getComplaintsReceived() + n);
                p.setLastComplaintAt(now);
            });
        }

        return first;
    }

    // -------------------------------------------------------------- Delivery

    private String handleDelivery(Mail mail, JsonNode delivery) {

        Instant ts = parseInstant(text(delivery, "timestamp"));
        String first = null;

        for (JsonNode r : delivery.path("recipients")) {
            String email = normalize(r.asText());
            if (email.isBlank()) continue;
            if (first == null) first = email;

            updateDelivery(mail, email, DeliveryStatus.DELIVERED,
                    null, null, null, ts, ts);
        }
        return first;
    }

    // ----------------------------------------------------------------- Delay

    private String handleDelay(Mail mail, JsonNode delay, Instant now) {

        String delayType = text(delay, "delayType"); // MailboxFull, General, InternalFailure, ...
        String first = null;

        for (JsonNode r : delay.path("delayedRecipients")) {
            String email = normalize(text(r, "emailAddress"));
            if (email.isBlank()) continue;
            if (first == null) first = email;

            updateDelivery(mail, email, DeliveryStatus.DELIVERY_DELAYED,
                    null, null, delayType + ": " + text(r, "diagnosticCode"),
                    null, now);
        }
        return first;
    }

    // ---------------------------------------------------------------- Reject

    private void handleReject(Mail mail, JsonNode reject, Instant now) {
        String reason = text(reject, "reason");

        for (MailDelivery d : mailDeliveryRepository.findByMailId(mail.getId())) {
            d.setStatus(DeliveryStatus.REJECTED);
            d.setDiagnosticMessage(reason);
            d.setLastEventAt(now);
            mailDeliveryRepository.save(d);
        }
    }

    // --------------------------------------------------------------- helpers

    private void updateDelivery(Mail mail, String email, DeliveryStatus status,
                                String bounceType, String bounceSubType,
                                String diagnostic, Instant deliveredAt, Instant eventAt) {

        mailDeliveryRepository.findByMailIdAndRecipientEmail(mail.getId(), email)
                .ifPresentOrElse(d -> {

                    DeliveryStatus current = d.getStatus();

                    // Events can arrive out of order.
                    if (status == DeliveryStatus.DELIVERED
                            && FINAL_BAD_STATES.contains(current)) {
                        return;
                    }
                    if ((status == DeliveryStatus.DELIVERY_DELAYED
                            || status == DeliveryStatus.TRANSIENT_BOUNCE)
                            && (current == DeliveryStatus.DELIVERED
                            || FINAL_BAD_STATES.contains(current))) {
                        return;
                    }

                    d.setStatus(status);
                    if (bounceType != null) d.setBounceType(bounceType);
                    if (bounceSubType != null) d.setBounceSubType(bounceSubType);
                    if (diagnostic != null) d.setDiagnosticMessage(diagnostic);
                    if (deliveredAt != null) d.setDeliveredAt(deliveredAt);
                    d.setLastEventAt(eventAt != null ? eventAt : Instant.now());

                    mailDeliveryRepository.save(d);

                }, () -> log.warn("No delivery row for mail {} / {}", mail.getId(), email));
    }

    private void restrictRecipient(String email, RestrictionType type,
                                   RestrictionReason reason, Instant until, Instant now) {

        RecipientRestriction existing =
                recipientRestrictionRepository.findByEmail(email).orElse(null);

        if (existing == null) {
            recipientRestrictionRepository.save(
                    RecipientRestriction.builder()
                            .email(email)
                            .type(type)
                            .reason(reason)
                            .createdAt(now)
                            .restrictedUntil(until)
                            .build());
            return;
        }

        // Never downgrade a permanent restriction.
        if (existing.getType() == RestrictionType.PERMANENT) {
            return;
        }

        existing.setType(type);
        existing.setReason(reason);
        existing.setRestrictedUntil(until);
        recipientRestrictionRepository.save(existing);
    }

    private void updateProfile(Mail mail, Instant now,
                               java.util.function.Consumer<UserAbuseProfile> change) {

        // Skip mails that have no internal sender.
        if (mail.getUserId() == null) return;

        // Row lock so concurrent events for the same user don't lose counter updates.
        UserAbuseProfile profile = abuseProfileRepository
                .findForUpdateByUserId(mail.getUserId())
                .orElseGet(() -> abuseProfileRepository.save(
                        UserAbuseProfile.builder().userId(mail.getUserId()).build()));

        change.accept(profile);
        abuseEvaluationService.evaluate(profile, now);
        abuseProfileRepository.save(profile);
    }

    private static String normalize(String email) {
        if (email == null) return "";
        return email.trim().replace("<", "").replace(">", "").toLowerCase(Locale.ROOT);
    }

    private static Instant parseInstant(String value) {
        try {
            return Instant.parse(value);
        } catch (Exception e) {
            return Instant.now();
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? "" : v.asText(); // asString() if asText() is gone in your Jackson 3 version
    }
}