package com.example.mail.dto;

import java.time.Instant;

public record EmailCursor(
        Instant createdAt,
        String id
) {}