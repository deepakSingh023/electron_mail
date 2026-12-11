package com.example.mail.service;

import com.example.mail.dto.SendMail;
import com.example.mail.entity.Mail;
import com.example.mail.entity.MailDelivery;
import com.example.mail.entity.User;
import com.example.mail.entity.UserAbuseProfile;
import com.example.mail.entity.UserSendingRestriction;
import com.example.mail.enums.DeliveryStatus;
import com.example.mail.enums.RecipientType;
import com.example.mail.enums.RestrictionType;
import com.example.mail.enums.UserRestrictionType;
import com.example.mail.exception_handling.exception.MailSendingException;
import com.example.mail.exception_handling.exception.UserDoesntExist;
import com.example.mail.repository.MailDeliveryRepository;
import com.example.mail.repository.MailRepository;
import com.example.mail.repository.RecipientRestrictionRepository;
import com.example.mail.repository.UserAbuseProfileRepository;
import com.example.mail.repository.UserRepository;
import com.example.mail.repository.UserSendingRestrictionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.Destination;
import software.amazon.awssdk.services.sesv2.model.EmailContent;
import software.amazon.awssdk.services.sesv2.model.RawMessage;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import software.amazon.awssdk.services.sesv2.model.SendEmailResponse;
import software.amazon.awssdk.services.sesv2.model.SesV2Exception;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Slf4j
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
    private final OutboundMimeBuilder mimeBuilder;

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
                .orElseThrow(() -> new UserDoesntExist("Sender not found"));

        // 1. Can this account send to the outside world right now?
        checkSenderRestriction(sender.getId());

        List<String> toRecipients = new ArrayList<>();
        List<String> ccRecipients = new ArrayList<>();

        if (sendToRecipient) {
            toRecipients.add(normalize(data.recipientEmail()));
        }

        if (sendToCc && data.ccMail() != null && !data.ccMail().isBlank()) {
            ccRecipients.add(normalize(data.ccMail()));
        }

        if (toRecipients.isEmpty() && ccRecipients.isEmpty()) {
            return;
        }

        // 2. Is any external recipient blocked (hard bounce / complaint)?
        toRecipients.forEach(this::checkRecipientRestriction);
        ccRecipients.forEach(this::checkRecipientRestriction);

        // 3. Build the MIME message (text + attachments from R2).
        byte[] raw = mimeBuilder.build(
                sender.getEmail(),
                toRecipients,
                ccRecipients,
                data.subject(),
                data.content(),
                data.attachmentIds()
        );

        SendEmailRequest.Builder request = SendEmailRequest.builder()
                .fromEmailAddress(sender.getEmail())
                .destination(Destination.builder()
                        .toAddresses(toRecipients)
                        .ccAddresses(ccRecipients)
                        .build())
                .content(EmailContent.builder()
                        .raw(RawMessage.builder()
                                .data(SdkBytes.fromByteArray(raw))
                                .build())
                        .build());

        if (configurationSetName != null && !configurationSetName.isBlank()) {
            request.configurationSetName(configurationSetName);
        }

        // 4. Send. Translate AWS errors into clean API errors.
        SendEmailResponse response;
        try {
            response = sesV2Client.sendEmail(request.build());
        } catch (SesV2Exception e) {
            log.error("SES rejected send for mail {}: {}", mail.getId(),
                    e.awsErrorDetails() != null ? e.awsErrorDetails().errorMessage() : e.getMessage());
            throw MailSendingException.providerFailure(
                    "The email service rejected this message", e);
        } catch (SdkClientException e) {
            log.error("Could not reach SES for mail {}", mail.getId(), e);
            throw MailSendingException.providerFailure(
                    "The email service is temporarily unavailable", e);
        }

        String sesMessageId = response.messageId();

        if (sesMessageId == null || sesMessageId.isBlank()) {
            throw MailSendingException.providerFailure(
                    "The email service did not confirm the message", null);
        }

        // 5. Link SES message ID to our Mail row (bounce events find the mail by this).
        mail.setSesOutboundMessageId(sesMessageId);
        mailRepository.save(mail);

        Instant now = Instant.now();

        // 6. One delivery row per recipient.
        toRecipients.forEach(e -> saveDelivery(mail.getId(), e, RecipientType.TO, now));
        ccRecipients.forEach(e -> saveDelivery(mail.getId(), e, RecipientType.CC, now));

        // 7. Count the send (row lock = no lost updates when bounce events arrive at the same time).
        UserAbuseProfile profile = userAbuseProfileRepository
                .findForUpdateByUserId(sender.getId())
                .orElseGet(() -> userAbuseProfileRepository.save(
                        UserAbuseProfile.builder().userId(sender.getId()).build()));

        profile.setExternalEmailsSent(profile.getExternalEmailsSent() + 1);
        profile.setExternalRecipientsSent(
                profile.getExternalRecipientsSent()
                        + toRecipients.size() + ccRecipients.size());
        profile.setLastEvaluatedAt(now);

        userAbuseProfileRepository.save(profile);
    }

    private void checkSenderRestriction(String userId) {

        List<UserSendingRestriction> restrictions = userSendingRestrictionRepository
                .findByUserIdAndActiveTrueOrderByCreatedAtDesc(userId);

        Instant now = Instant.now();

        for (UserSendingRestriction restriction : restrictions) {

            if (restriction.getRestrictionType() == UserRestrictionType.WARNING) {
                continue;
            }

            Instant expiry = restriction.getRestrictedUntil();

            if (expiry != null && !expiry.isAfter(now)) {
                restriction.setActive(false);
                restriction.setLiftedAt(now);
                userSendingRestrictionRepository.save(restriction);
                continue;
            }

            throw MailSendingException.restricted(
                    "Sending email to external addresses is restricted for your account"
                            + (expiry != null ? " until " + expiry : "") + ".");
        }
    }

    private void checkRecipientRestriction(String email) {

        recipientRestrictionRepository.findByEmail(email).ifPresent(restriction -> {

            if (restriction.getType() == RestrictionType.PERMANENT) {
                throw MailSendingException.recipientBlocked(
                        "Cannot send to " + email
                                + ": this address is permanently blocked (it bounced or reported spam).");
            }

            Instant expiry = restriction.getRestrictedUntil();

            if (expiry == null || expiry.isAfter(Instant.now())) {
                throw MailSendingException.recipientBlocked(
                        "Cannot send to " + email + " right now. Try again later.");
            }
            // Expired temporary restriction: ignore, keep row for history.
        });
    }

    private void saveDelivery(String mailId, String email, RecipientType type, Instant now) {
        mailDeliveryRepository.save(
                MailDelivery.builder()
                        .mailId(mailId)
                        .recipientEmail(email)
                        .recipientType(type)
                        .status(DeliveryStatus.SUBMITTED)
                        .submittedAt(now)
                        .lastEventAt(now)
                        .build());
    }

    private String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}