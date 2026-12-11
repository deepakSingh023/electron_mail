package com.example.mail.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Verifies that an SNS HTTP message really came from AWS.
 * Without this, anyone can POST fake "bounce" events and restrict any user/recipient.
 */
@Slf4j
@Component
public class SnsSignatureVerifier {

    private static final Pattern SNS_HOST =
            Pattern.compile("^sns\\.[a-z0-9-]+\\.amazonaws\\.com(\\.cn)?$");

    private final Map<String, PublicKey> certCache = new ConcurrentHashMap<>();

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    /** Comma separated: SES events topic + SES inbound-mail topic. */
    @Value("#{'${aws.sns.allowed-topic-arns}'.split(',')}")
    private List<String> allowedTopicArns;

    public boolean isValid(JsonNode root) {
        try {
            String topicArn = text(root, "TopicArn");
            if (allowedTopicArns.stream().map(String::trim).noneMatch(topicArn::equals)) {
                log.warn("SNS message from unexpected topic {}", topicArn);
                return false;
            }

            String certUrl = text(root, "SigningCertURL");
            if (!isTrustedSnsUrl(certUrl) || !certUrl.endsWith(".pem")) {
                return false;
            }

            String algorithm = switch (text(root, "SignatureVersion")) {
                case "1" -> "SHA1withRSA";
                case "2" -> "SHA256withRSA";
                default -> null;
            };
            if (algorithm == null) {
                return false;
            }

            Signature signature = Signature.getInstance(algorithm);
            signature.initVerify(publicKey(certUrl));
            signature.update(stringToSign(root).getBytes(StandardCharsets.UTF_8));

            return signature.verify(
                    Base64.getDecoder().decode(text(root, "Signature"))
            );
        } catch (Exception e) {
            log.warn("SNS signature verification failed", e);
            return false;
        }
    }

    /** Confirms the HTTPS subscription (call only after isValid()). */
    public void confirmSubscription(JsonNode root) throws Exception {
        String url = text(root, "SubscribeURL");

        if (!isTrustedSnsUrl(url)) {
            throw new SecurityException("Untrusted SubscribeURL");
        }

        http.send(
                HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(10))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.discarding()
        );
    }

    private PublicKey publicKey(String certUrl) throws Exception {
        PublicKey cached = certCache.get(certUrl);
        if (cached != null) {
            return cached;
        }

        HttpResponse<java.io.InputStream> response = http.send(
                HttpRequest.newBuilder(URI.create(certUrl))
                        .timeout(Duration.ofSeconds(10))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofInputStream()
        );

        try (var in = response.body()) {
            X509Certificate cert = (X509Certificate) CertificateFactory
                    .getInstance("X.509")
                    .generateCertificate(in);
            cert.checkValidity();
            certCache.put(certUrl, cert.getPublicKey());
            return cert.getPublicKey();
        }
    }

    private boolean isTrustedSnsUrl(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equals(uri.getScheme())
                    && uri.getHost() != null
                    && SNS_HOST.matcher(uri.getHost()).matches();
        } catch (Exception e) {
            return false;
        }
    }

    private String stringToSign(JsonNode root) {
        String type = text(root, "Type");

        List<String> keys;
        if ("Notification".equals(type)) {
            keys = root.has("Subject") && !root.get("Subject").isNull()
                    ? List.of("Message", "MessageId", "Subject",
                    "Timestamp", "TopicArn", "Type")
                    : List.of("Message", "MessageId",
                    "Timestamp", "TopicArn", "Type");
        } else {
            keys = List.of("Message", "MessageId", "SubscribeURL",
                    "Timestamp", "Token", "TopicArn", "Type");
        }

        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            sb.append(key).append('\n')
                    .append(text(root, key)).append('\n');
        }
        return sb.toString();
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? "" : v.asText(); // asString() if asText() is gone in your Jackson 3 version
    }
}