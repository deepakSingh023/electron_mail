package com.example.mail.service;


import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;
import java.util.UUID;
import java.time.Duration;


@Service
@RequiredArgsConstructor
public class AttachmentUploadService {

    private final S3Presigner r2Presigner;

    @Value("${cloudflare.r2.bucket}")
    private String bucket;

    public String generateUploadUrl(String filename) {

        String objectKey = "attachments/" + UUID.randomUUID()
                + "/" + filename;

        PutObjectRequest putRequest = PutObjectRequest.builder()
                .bucket(bucket)
                .key(objectKey)
                .build();

        PutObjectPresignRequest presignRequest =
                PutObjectPresignRequest.builder()
                        .signatureDuration(Duration.ofMinutes(10))
                        .putObjectRequest(putRequest)
                        .build();

        return r2Presigner.presignPutObject(presignRequest)
                .url()
                .toString();
    }
}