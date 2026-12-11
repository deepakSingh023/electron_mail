package com.example.mail.service;

import com.example.mail.dto.ParsedInboundEmail;
import com.example.mail.entity.Mail;
import com.example.mail.entity.User;
import com.example.mail.repository.MailRepository;
import com.example.mail.repository.UserRepository;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

@Slf4j
@Service
@RequiredArgsConstructor
public class SesInboundNotificationServiceImpl
        implements SesInboundNotificationService {

    private final ObjectMapper objectMapper;
    private final S3Client s3Client;   // @Primary AWS client
    private final MimeEmailParser mimeEmailParser;
    private final UserRepository userRepository;
    private final MailRepository mailRepository;
    private final ExternalEmailEncryptionService encryptionService;

    @Value("${aws.ses.inbound-bucket}")
    private String inboundBucket;

    @Override
    public void handle(String sesNotificationJson) {

        JsonNode root = objectMapper.readTree(sesNotificationJson);

        // SES also sends setup/test messages: ignore anything that is not a received mail.
        if (!"Received".equals(text(root, "notificationType"))) {
            log.debug("Ignoring SES notification type {}", text(root, "notificationType"));
            return;
        }

        JsonNode receipt = root.path("receipt");
        JsonNode action = receipt.path("action");

        String bucket = text(action, "bucketName");
        String objectKey = text(action, "objectKey");
        String sesMessageId = text(root.path("mail"), "messageId");

        if (!inboundBucket.equals(bucket)) {
            log.error("Inbound mail from unexpected bucket '{}', dropped", bucket);
            return;
        }
        if (objectKey.isBlank() || sesMessageId.isBlank()) {
            log.error("Inbound notification without object key / message id, dropped");
            return;
        }

        // Drop spam and viruses that SES already flagged.
        if ("FAIL".equals(text(receipt.path("virusVerdict"), "status"))
                || "FAIL".equals(text(receipt.path("spamVerdict"), "status"))) {
            log.info("Dropped inbound mail {} (spam/virus verdict FAIL)", sesMessageId);
            return;
        }

        // Which ElectronMail users is it for? (may be several)
        List<String> recipients = new java.util.ArrayList<>();
        for (JsonNode r : receipt.path("recipients")) {
            String email = r.asText().trim().toLowerCase(Locale.ROOT);
            if (!email.isBlank()) recipients.add(email);
        }
        if (recipients.isEmpty()) {
            return;
        }

        // Skip download entirely if every recipient is already stored (retry case).
        boolean allDone = recipients.stream().allMatch(r ->
                mailRepository.existsBySesInboundMessageId(storageKey(sesMessageId, r)));
        if (allDone) {
            return;
        }

        try {
            byte[] rawEmail = s3Client.getObjectAsBytes(
                    GetObjectRequest.builder().bucket(bucket).key(objectKey).build()
            ).asByteArray();

            MimeMessage message = new MimeMessage(
                    Session.getInstance(new Properties()),
                    new ByteArrayInputStream(rawEmail));

            ParsedInboundEmail parsed = mimeEmailParser.parse(message);

            String sender = parsed.senderEmail() == null ? "unknown" : parsed.senderEmail();

            // Real ElectronMail users never arrive through SES inbound (internal mail is
            // delivered directly), so this is somebody pretending to be one of us.
            if (sender.toLowerCase(Locale.ROOT).contains("@electronmail.com")) {
                log.warn("Dropped spoofed inbound mail {} claiming sender {}", sesMessageId, sender);
                return;
            }

            byte[] payload = objectMapper.writeValueAsBytes(parsed);

            for (String recipient : recipients) {

                String key = storageKey(sesMessageId, recipient);

                if (mailRepository.existsBySesInboundMessageId(key)) {
                    continue;
                }

                User receiver = userRepository.findByEmail(recipient).orElse(null);

                if (receiver == null) {
                    // Unknown address: do NOT throw, or SNS would retry forever.
                    log.info("Inbound mail for unknown user {}, ignored", recipient);
                    continue;
                }

                String encrypted = encryptionService.encrypt(payload, receiver.getPublic_key());

                mailRepository.save(Mail.builder()
                        .userId(null)
                        .user_mail(sender)
                        .receiverId(receiver.getId())
                        .receiver_mail(receiver.getEmail())
                        .subject("[Encrypted external email]")
                        .content(encrypted)
                        .attachment(List.of())
                        .sesInboundMessageId(key)
                        .created_at(Instant.now())
                        .build());
            }

        } catch (MessagingException | IOException e) {
            throw new IllegalStateException("Failed to process inbound email", e);
        }
    }

    /** One stored Mail per (SES message, recipient): sesInboundMessageId is unique. */
    private static String storageKey(String sesMessageId, String recipient) {
        return sesMessageId + ":" + recipient;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? "" : v.asText(); // asString() if asText() doesn't compile on your Jackson 3
    }
}