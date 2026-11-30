package com.example.mail.dto;

import java.util.List;

public record EmailPageResponse(
        List<EmailResponse> emails,
        EmailCursor nextCursor,
        boolean hasMore
) {}