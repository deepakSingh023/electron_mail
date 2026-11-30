package com.example.mail.dto;

public record PresignedUploadRequest(
        String contentType,
        long fileSize
) {}