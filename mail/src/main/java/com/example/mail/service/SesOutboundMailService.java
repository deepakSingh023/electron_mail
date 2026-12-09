package com.example.mail.service;

import com.example.mail.dto.SendMail;
import com.example.mail.entity.*;
import com.example.mail.enums.DeliveryStatus;
import com.example.mail.enums.RestrictionType;
import com.example.mail.enums.UserRestrictionType;
import com.example.mail.exception_handling.exception.UserDoesntExist;
import com.example.mail.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class SesOutboundMailService {

    private final SesV2Client sesV2Client;
    private final UserRepository userRepository;
    private final MailRepository mailRepository;
    private final MailDeliveryRepository mailDeliveryRepository;
    private final RecipientRestrictionRepository recipientRestrictionRepository;
    private final UserSendingRestrictionRepository userSendingRestrictionRepository;
    private final UserAbuseProfileRepository userAbuseProfileRepository;

    @Value("${aws.ses.configuration-set:}")
    private String configurationSetName;

    @Transactional
    public void send(
            Mail mail,
            SendMail data,
            boolean sendToRecipient,
            boolean sendToCc
    ) {

        User sender = userRepository.findById(mail.getUserId())
                .orElseThrow(() ->
                        new UserDoesntExist("Sender not found"));

        // 1. Check whether the sender can send external email.
        checkSenderRestriction(sender.getId());

        List<String> toRecipients = new ArrayList<>();
        List<String> ccRecipients = new ArrayList<>();

        if (sendToRecipient) {
            toRecipients.add(normalize(data.recipientEmail()));
        }

        if (sendToCc
                && data.ccMail() != null
                && !data.ccMail().isBlank()) {
            ccRecipients.add(normalize(data.ccMail()));
        }

        if (toRecipients.isEmpty() && ccRecipients.isEmpty()) {
            return;
        }

        // 2. Check every external recipient before sending anything.
        for (String email : toRecipients) {
            checkRecipientRestriction(email);
        }

        for (String email : ccRecipients) {
            checkRecipientRestriction(email);
        }

        // 3. Build separate TO and CC destinations.
        Destination destination = Destination.builder()
                .toAddresses(toRecipients)
                .ccAddresses(ccRecipients)
                .build();

        Content subject = Content.builder()
                .data(data.subject())
                .charset("UTF-8")
                .build();

        Content bodyContent = Content.builder()
                .data(data.content())
                .charset("UTF-8")
                .build();

        Body body = Body.builder()
                .text(bodyContent)
                .build();

        Message message = Message.builder()
                .subject(subject)
                .body(body)
                .build();

        SendEmailRequest.Builder requestBuilder = SendEmailRequest.builder()
                .fromEmailAddress(sender.getEmail())
                .destination(destination)
                .content(EmailContent.builder()
                        .simple(message)
                        .build());

        if (configurationSetName != null
                && !configurationSetName.isBlank()) {
            requestBuilder.configurationSetName(configurationSetName);
        }

        // 4. Send through SES and capture its message ID.
        SendEmailResponse response =
                sesV2Client.sendEmail(requestBuilder.build());

        String sesMessageId = response.messageId();

        if (sesMessageId == null || sesMessageId.isBlank()) {
            throw new IllegalStateException(
                    "SES did not return a message ID"
            );
        }

        // 5. Link SES message ID to our original Mail record.
        mail.setSesOutboundMessageId(sesMessageId);
        mailRepository.save(mail);

        Instant now = Instant.now();

        // 6. Create recipient-level delivery records.
        for (String email : toRecipients) {
            saveDelivery(mail.getId(), email, "TO", now);
        }

        for (String email : ccRecipients) {
            saveDelivery(mail.getId(), email, "CC", now);
        }

        // 7. Update sender's external sending count.
        UserAbuseProfile profile = userAbuseProfileRepository
                .findByUserId(sender.getId())
                .orElseGet(() -> UserAbuseProfile.builder()
                        .userId(sender.getId())
                        .build());

        profile.setExternalEmailsSent(
                profile.getExternalEmailsSent() + 1
        );

        profile.setExternalRecipientsSent(
                profile.getExternalRecipientsSent()
                        + toRecipients.size()
                        + ccRecipients.size()
        );

        profile.setLastEvaluatedAt(now);

        userAbuseProfileRepository.save(profile);
    }

    private void checkSenderRestriction(String userId) {

        List<UserSendingRestriction> restrictions =
                userSendingRestrictionRepository
                        .findByUserIdAndActiveTrueOrderByCreatedAtDesc(userId);

        Instant now = Instant.now();

        for (UserSendingRestriction restriction : restrictions) {

            if (restriction.getRestrictionType()
                    == UserRestrictionType.WARNING) {
                continue;
            }

            Instant expiry = restriction.getRestrictedUntil();

            if (expiry != null && !expiry.isAfter(now)) {
                restriction.setActive(false);
                restriction.setLiftedAt(now);
                userSendingRestrictionRepository.save(restriction);
                continue;
            }

            throw new IllegalStateException(
                    "External email sending is restricted for this account."
            );
        }
    }

    private void checkRecipientRestriction(String email) {

        recipientRestrictionRepository.findByEmail(email)
                .ifPresent(restriction -> {

                    Instant now = Instant.now();

                    if (restriction.getType() == RestrictionType.PERMANENT) {
                        throw new IllegalStateException(
                                "Cannot send to " + email
                                        + ": permanent bounce restriction."
                        );
                    }

                    Instant expiry = restriction.getRestrictedUntil();

                    if (expiry == null || expiry.isAfter(now)) {
                        throw new IllegalStateException(
                                "Cannot send to " + email
                                        + ": temporary restriction is active."
                        );
                    }

                    // Temporary restriction has expired.
                    // Leave the record for historical purposes.
                });
    }

    private void saveDelivery(
            String mailId,
            String email,
            String recipientType,
            Instant now
    ) {

        mailDeliveryRepository.save(
                MailDelivery.builder()
                        .mailId(mailId)
                        .recipientEmail(email)
                        .recipientType(
                                com.example.mail.enums.RecipientType.valueOf(
                                        recipientType
                                )
                        )
                        .status(DeliveryStatus.SUBMITTED)
                        .submittedAt(now)
                        .lastEventAt(now)
                        .build()
        );
    }

    private String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}