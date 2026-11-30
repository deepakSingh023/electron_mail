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
public class  SesInboundNotificationServiceImpl
        implements SesInboundNotificationService {

    private final ObjectMapper objectMapper;
    private final S3Client s3Client;
    private final MimeEmailParser mimeEmailParser;
    private final UserRepository userRepository;
    private final MailRepository mailRepository;
    private final ExternalEmailEncryptionService encryptionService;

    @Override
    public void handle(SnsNotification notification) {

        if (!"Notification".equals(notification.type())) {
            return;
        }

        try {
            SesReceiptNotification sesNotification =
                    objectMapper.readValue(
                            notification.message(),
                            SesReceiptNotification.class
                    );

            String bucket = sesNotification.receipt()
                    .action().bucketName();

            String objectKey = sesNotification.receipt()
                    .action().objectKey();

            byte[] rawEmail = s3Client.getObjectAsBytes(
                    GetObjectRequest.builder()
                            .bucket(bucket)
                            .key(objectKey)
                            .build()
            ).asByteArray();

            Session session = Session.getInstance(new Properties());

            MimeMessage message = new MimeMessage(
                    session,
                    new ByteArrayInputStream(rawEmail)
            );

            // Parse incoming email
            ParsedInboundEmail parsed = mimeEmailParser.parse(message);

            String sender = parsed.senderEmail();

            // Find recipient
            String recipientEmail = sesNotification.receipt()
                    .recipients()
                    .stream()
                    .findFirst()
                    .orElseThrow(() ->
                            new IllegalArgumentException(
                                    "No recipient in SES notification"
                            ));

            User receiver = userRepository.findByEmail(recipientEmail)
                    .orElseThrow(() ->
                            new UserDoesntExist(
                                    "ElectronMail recipient not found"
                            ));

            // Serialize complete email
            byte[] emailPayload = objectMapper.writeValueAsBytes(parsed);

            // Encrypt using recipient's public key
            String encryptedPayload = encryptionService.encrypt(
                    emailPayload,
                    receiver.getPublic_key()
            );

            // Save encrypted email
            Mail mail = Mail.builder()
                    .userId(null)
                    .user_mail(sender)
                    .receiverId(receiver.getId())
                    .receiver_mail(receiver.getEmail())
                    .subject("[Encrypted external email]")
                    .content(encryptedPayload)
                    .attachment(List.of())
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