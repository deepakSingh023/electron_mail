package com.example.mail.controller;

import com.example.mail.service.SesEventProcessingService;
import com.example.mail.service.SesEventProcessingService.SesEventNotReadyException;
import com.example.mail.util.SnsSignatureVerifier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Receives SNS HTTPS callbacks for SES *outbound* events.
 * SNS sends Content-Type text/plain, so the body is read as a raw String.
 */
@Slf4j
@RestController
@RequestMapping("/api/inbound/ses-events")
@RequiredArgsConstructor
public class SesEventController {

    private final ObjectMapper objectMapper;
    private final SnsSignatureVerifier verifier;
    private final SesEventProcessingService processingService;

    @PostMapping(consumes = MediaType.ALL_VALUE)
    public ResponseEntity<Void> receive(@RequestBody String body) {

        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (JacksonException e) {
            return ResponseEntity.badRequest().build();
        }

        if (!verifier.isValid(root)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        String type = root.path("Type").asText();

        try {
            switch (type) {
                case "SubscriptionConfirmation" -> verifier.confirmSubscription(root);
                case "Notification" -> processingService.process(
                        root.path("MessageId").asText(),
                        root.path("Message").asText());
                default -> { /* UnsubscribeConfirmation etc. */ }
            }
        } catch (SesEventNotReadyException e) {
            // Mail row not committed yet -> non-2xx makes SNS retry later.
            log.info("SES event too early, asking SNS to retry: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        } catch (Exception e) {
            log.error("Failed to process SNS message", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }

        return ResponseEntity.ok().build();
    }
}