package com.example.mail.exception_handling.exception;

public class MailDoesntExist extends RuntimeException {
    public MailDoesntExist(String message) {
        super(message);
    }
}
