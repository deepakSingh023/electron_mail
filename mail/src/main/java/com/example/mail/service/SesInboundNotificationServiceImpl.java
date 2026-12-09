package com.example.mail.service;

import com.example.mail.dto.ParsedInboundEmail;
import com.example.mail.dto.SesReceiptNotification;
import com.example.mail.dto.SnsNotification;
import com.example.mail.entity.Mail;
import com.example.mail.entity.User;
import com.example.mail.exception_handling.exception.UserDoesntExist;
import com.example.mail.repository.MailRepository;
import com.example.mail.repository.UserRepository;

import tools.jackson.databind.ObjectMapper;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Properties;

@Service
@RequiredArgsConstructor
public class SesInboundNotificationServiceImpl
        implements SesInboundNotificationService {

    private final ObjectMapper objectMapper;
    private final S3Client s3Client;
    private final MimeEmailParser mimeEmailParser;
    private final UserRepository userRepository;
    private final MailRepository mailRepository;
    private final ExternalEmailEncryptionService encryptionService;

    @Value("${aws.ses.inbound-bucket}")
    private String inboundBucket;

    @Override
    public void handle(SnsNotification notification) {

        // 1. Validate notification type
        if (notification == null ||
                !"Notification".equals(notification.type())) {
            throw new IllegalArgumentException(
                    "Invalid SNS notification type"
            );
        }

        try {

            // 2. Deserialize SES notification
            SesReceiptNotification sesNotification =
                    objectMapper.readValue(
                            notification.message(),
                            SesReceiptNotification.class
                    );

            if (sesNotification.receipt() == null ||
                    sesNotification.receipt().action() == null) {
                throw new IllegalArgumentException(
                        "Invalid SES receipt notification"
                );
            }

            // 3. Validate S3 bucket
            String bucket = sesNotification.receipt()
                    .action().bucketName();

            String objectKey = sesNotification.receipt()
                    .action().objectKey();

            if (!inboundBucket.equals(bucket)) {
                throw new SecurityException(
                        "Unexpected inbound email bucket"
                );
            }

            if (objectKey == null || objectKey.isBlank()) {
                throw new IllegalArgumentException(
                        "Missing S3 object key"
                );
            }

            // 4. Extract SES message ID
            String sesMessageId = sesNotification.mail().messageId();

            if (sesMessageId == null || sesMessageId.isBlank()) {
                throw new IllegalArgumentException(
                        "Missing SES message ID"
                );
            }

            // 5. Idempotency check
            if (mailRepository.existsBySesInboundMessageId(sesMessageId)) {
                return;
            }

            // 6. Validate recipient count
            List<String> recipients =
                    sesNotification.receipt().recipients();

            if (recipients == null || recipients.size() != 1) {
                throw new IllegalArgumentException(
                        "Expected exactly one recipient"
                );
            }

            String recipientEmail = recipients.get(0);

            // 7. Download raw email from AWS S3
            byte[] rawEmail = s3Client.getObjectAsBytes(
                    GetObjectRequest.builder()
                            .bucket(bucket)
                            .key(objectKey)
                            .build()
            ).asByteArray();

            // 8. Parse MIME email
            Session session = Session.getInstance(new Properties());

            MimeMessage message = new MimeMessage(
                    session,
                    new ByteArrayInputStream(rawEmail)
            );

            ParsedInboundEmail parsed =
                    mimeEmailParser.parse(message);

            String sender = parsed.senderEmail();

            // 9. Find ElectronMail recipient
            User receiver = userRepository.findByEmail(recipientEmail)
                    .orElseThrow(() ->
                            new UserDoesntExist(
                                    "ElectronMail recipient not found"
                            ));

            // 10. Serialize complete email
            byte[] emailPayload =
                    objectMapper.writeValueAsBytes(parsed);

            // 11. Encrypt using recipient's public key
            String encryptedPayload = encryptionService.encrypt(
                    emailPayload,
                    receiver.getPublic_key()
            );

            // 12. Save encrypted email
            Mail mail = Mail.builder()
                    .userId(null)
                    .user_mail(sender)
                    .receiverId(receiver.getId())
                    .receiver_mail(receiver.getEmail())
                    .subject("[Encrypted external email]")
                    .content(encryptedPayload)
                    .attachment(List.of())
                    .sesInboundMessageId(sesMessageId)
                    .created_at(Instant.now())
                    .build();

            mailRepository.save(mail);

        } catch (MessagingException | IOException e) {

            throw new IllegalStateException(
                    "Failed to process inbound email", e
            );
        }
    }
}