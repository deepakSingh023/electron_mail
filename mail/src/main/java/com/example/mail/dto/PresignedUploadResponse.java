package com.example.mail.dto;

import java.time.Instant;

public record PresignedUploadResponse(
        String uploadUrl,
        String objectKey,
        Instant expiresAt
) {}