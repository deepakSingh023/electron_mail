package com.example.mail.exception_handling.exception;

public class EmailSendingLimitReached extends RuntimeException {
    public EmailSendingLimitReached(String message) {
        super(message);
    }
}
