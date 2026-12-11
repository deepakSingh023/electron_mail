package com.example.mail.Config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;

@Configuration
public class R2Config {

    @Value("${cloudflare.r2.account-id}")
    private String accountId;

    @Value("${cloudflare.r2.access-key-id}")
    private String accessKey;

    @Value("${cloudflare.r2.secret-access-key}")
    private String secretKey;

    @Value("${aws.region}")
    private String awsRegion;

    private URI r2Endpoint() {
        return URI.create("https://" + accountId + ".r2.cloudflarestorage.com");
    }

    private StaticCredentialsProvider r2Credentials() {
        return StaticCredentialsProvider.create(
                AwsBasicCredentials.create(accessKey, secretKey));
    }

    @Bean
    public S3Presigner r2Presigner() {
        return S3Presigner.builder()
                .endpointOverride(r2Endpoint())
                .region(Region.of("auto"))
                .credentialsProvider(r2Credentials())
                .serviceConfiguration(
                        S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
    }

    /** Cloudflare R2 client: used to download attachments when sending mail. */
    @Bean
    public S3Client r2S3Client() {
        return S3Client.builder()
                .endpointOverride(r2Endpoint())
                .region(Region.of("auto"))
                .credentialsProvider(r2Credentials())
                .serviceConfiguration(
                        S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
    }

    /** AWS S3 client (inbound SES mail bucket). Uses the EC2 IAM role. @Primary = default S3Client. */
    @Bean
    @Primary
    public S3Client awsS3Client() {
        return S3Client.builder()
                .region(Region.of(awsRegion))
                .build();
    }
}