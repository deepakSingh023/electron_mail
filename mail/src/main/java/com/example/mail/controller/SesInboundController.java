package com.example.mail.controller;

import com.example.mail.service.SesInboundNotificationService;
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

/** Receives SNS callbacks for mail arriving from OUTSIDE (Gmail, Yahoo, ...). */
@Slf4j
@RestController
@RequestMapping("/api/inbound/ses")
@RequiredArgsConstructor
public class SesInboundController {

    private final ObjectMapper objectMapper;
    private final SnsSignatureVerifier verifier;
    private final SesInboundNotificationService notificationService;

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

        try {
            switch (root.path("Type").asText()) {
                case "SubscriptionConfirmation" -> verifier.confirmSubscription(root);
                case "Notification" ->
                        notificationService.handle(root.path("Message").asText());
                default -> { /* UnsubscribeConfirmation etc. */ }
            }
        } catch (Exception e) {
            // 500 -> SNS retries. Safe because saving is idempotent.
            log.error("Failed to process inbound mail notification", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }

        return ResponseEntity.ok().build();
    }
}