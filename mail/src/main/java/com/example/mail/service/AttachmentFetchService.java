package com.example.mail.service;

import com.example.mail.exception_handling.exception.MailSendingException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.net.URLConnection;
import java.util.Locale;
import java.util.Set;

/** Downloads uploaded attachments from Cloudflare R2. */
@Slf4j
@Service
public class AttachmentFetchService {

    private static final Set<String> BLOCKED_EXTENSIONS = Set.of(
            "exe", "bat", "cmd", "com", "scr", "js", "vbs", "jar", "msi", "ps1");

    public record Attachment(String filename, String contentType, byte[] bytes) {}

    private final S3Client r2Client;
    private final String bucket;

    public AttachmentFetchService(
            @Qualifier("r2S3Client") S3Client r2Client,
            @Value("${cloudflare.r2.bucket}") String bucket) {
        this.r2Client = r2Client;
        this.bucket = bucket;
    }

    /**
     * @param key            R2 object key, e.g. attachments/{uuid}/report.pdf
     * @param remainingBytes how many more bytes the email may still contain
     */
    public Attachment fetch(String key, long remainingBytes) {

        if (key == null || !key.startsWith("attachments/")
                || key.contains("..") || key.length() > 600) {
            throw MailSendingException.invalid("Invalid attachment reference");
        }

        String filename = key.substring(key.lastIndexOf('/') + 1);
        String extension = filename.contains(".")
                ? filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)
                : "";

        if (BLOCKED_EXTENSIONS.contains(extension)) {
            throw MailSendingException.invalid(
                    "Attachment type ." + extension + " is not allowed");
        }

        try {
            HeadObjectResponse head = r2Client.headObject(b -> b.bucket(bucket).key(key));

            if (head.contentLength() > remainingBytes) {
                throw MailSendingException.invalid(
                        "Attachments are too large (maximum 15 MB in total)");
            }

            byte[] bytes = r2Client
                    .getObjectAsBytes(b -> b.bucket(bucket).key(key))
                    .asByteArray();

            String contentType = URLConnection.guessContentTypeFromName(filename);
            if (contentType == null) {
                contentType = head.contentType() != null
                        && !head.contentType().startsWith("binary/")
                        ? head.contentType()
                        : "application/octet-stream";
            }

            return new Attachment(filename, contentType, bytes);

        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                throw MailSendingException.invalid("Attachment not found: " + filename);
            }
            log.error("R2 error fetching {}", key, e);
            throw MailSendingException.providerFailure("Could not load attachment", e);
        } catch (SdkException e) {
            log.error("R2 unreachable fetching {}", key, e);
            throw MailSendingException.providerFailure("Could not load attachment", e);
        }
    }
}