package com.example.mail.service;

import com.example.mail.dto.ParsedInboundEmail;
import com.example.mail.dto.SesReceiptNotification;
import com.example.mail.dto.SnsNotification;

import com.example.mail.entity.Mail;
import com.example.mail.entity.User;
import com.example.mail.exception_handling.exception.UserDoesntExist;
import com.example.mail.repository.MailRepository;
import com.example.mail.repository.UserRepository;
import software.amazon.awssdk.thirdparty.jackson.core.JsonProcessingException;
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
public class SesInboundNotificationServiceImpl
        implements SesInboundNotificationService {

    private final ObjectMapper objectMapper;
    private final S3Client s3Client;
    private final MimeEmailParser mimeEmailParser;
    private final UserRepository userRepository;
    private final MailRepository mailRepository;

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

            ParsedInboundEmail parsed = mimeEmailParser.parse(message);


            String sender = parsed.senderEmail();
            String subject = parsed.subject();
            String textBody = parsed.textBody();
            String htmlBody = parsed.htmlBody();

            List<ParsedInboundEmail.ParsedAttachment> attachments =
                    parsed.attachments();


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

            Mail mail = Mail.builder()
                    .userId(null) // External sender has no ElectronMail user ID
                    .user_mail(sender)
                    .receiverId(receiver.getId())
                    .receiver_mail(receiver.getEmail())
                    .subject(subject)
                    .content(textBody)
                    .attachment(List.of()) // Populate after storing attachments
                    .created_at(Instant.now())
                    .build();

            mailRepository.save(mail);

        }catch (MessagingException | IOException e) {
            throw new IllegalStateException(
                    "Failed to process inbound email", e
            );
        }
    }
}