package com.example.mail.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.time.Duration;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AttachmentUploadService {

    private final S3Presigner r2Presigner;

    @Value("${cloudflare.r2.bucket}")
    private String bucket;

    /**
     * Returns a presigned PUT url. The frontend must later send the returned OBJECT KEY
     * ("attachments/{uuid}/{filename}") as the attachment id when sending mail.
     */
    public String generateUploadUrl(String filename) {

        String safeName = filename == null ? "" :
                filename.replaceAll("[/\\\\\\p{Cntrl}]", "_")
                        .replaceAll("^\\.+", "");

        if (safeName.isBlank()) safeName = "file";
        if (safeName.length() > 150) safeName = safeName.substring(safeName.length() - 150);

        String objectKey = "attachments/" + UUID.randomUUID() + "/" + safeName;

        PutObjectRequest putRequest = PutObjectRequest.builder()
                .bucket(bucket)
                .key(objectKey)
                .build();

        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(10))
                .putObjectRequest(putRequest)
                .build();

        return r2Presigner.presignPutObject(presignRequest).url().toString();
    }
}