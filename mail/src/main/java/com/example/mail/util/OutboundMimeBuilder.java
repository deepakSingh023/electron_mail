package com.example.mail.service;

import com.example.mail.exception_handling.exception.MailSendingException;
import jakarta.activation.DataHandler;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.internet.MimeUtility;
import jakarta.mail.util.ByteArrayDataSource;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Date;
import java.util.List;
import java.util.Properties;

/** Builds the raw MIME message (text body + attachments) that is sent through SES. */
@Component
@RequiredArgsConstructor
public class OutboundMimeBuilder {

    private static final int MAX_ATTACHMENTS = 10;
    private static final long MAX_TOTAL_BYTES = 15L * 1024 * 1024;

    private final AttachmentFetchService attachmentFetchService;

    public byte[] build(
            String from,
            List<String> to,
            List<String> cc,
            String subject,
            String body,
            List<String> attachmentIds
    ) {
        List<String> attachments = attachmentIds == null ? List.of() : attachmentIds;

        if (attachments.size() > MAX_ATTACHMENTS) {
            throw MailSendingException.invalid(
                    "Too many attachments (maximum " + MAX_ATTACHMENTS + ")");
        }

        try {
            MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));

            message.setFrom(new InternetAddress(from));
            for (String address : to) {
                message.addRecipient(Message.RecipientType.TO, new InternetAddress(address));
            }
            for (String address : cc) {
                message.addRecipient(Message.RecipientType.CC, new InternetAddress(address));
            }

            // Strip CR/LF so a subject can never inject extra headers.
            String cleanSubject = subject == null
                    ? "" : subject.replaceAll("[\\r\\n]+", " ").trim();
            message.setSubject(cleanSubject, "UTF-8");
            message.setSentDate(new Date());

            String text = body == null ? "" : body;

            if (attachments.isEmpty()) {
                message.setText(text, "UTF-8");
            } else {
                MimeMultipart mixed = new MimeMultipart("mixed");

                MimeBodyPart textPart = new MimeBodyPart();
                textPart.setText(text, "UTF-8");
                mixed.addBodyPart(textPart);

                long remaining = MAX_TOTAL_BYTES;

                for (String key : attachments) {
                    AttachmentFetchService.Attachment a =
                            attachmentFetchService.fetch(key, remaining);
                    remaining -= a.bytes().length;

                    MimeBodyPart part = new MimeBodyPart();
                    part.setDataHandler(new DataHandler(
                            new ByteArrayDataSource(a.bytes(), a.contentType())));
                    part.setFileName(MimeUtility.encodeText(a.filename(), "UTF-8", null));
                    part.setDisposition(Part.ATTACHMENT);
                    mixed.addBodyPart(part);
                }

                message.setContent(mixed);
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            message.writeTo(out);
            return out.toByteArray();

        } catch (AddressException e) {
            throw MailSendingException.invalid("Invalid email address");
        } catch (MessagingException | IOException e) {
            throw MailSendingException.providerFailure("Could not build the email", e);
        }
    }
}