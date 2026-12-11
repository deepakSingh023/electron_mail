package com.example.mail.exception_handling.exception;

import org.springframework.http.HttpStatus;

/** One exception for every "sending an email failed" case, carrying its HTTP status. */
public class MailSendingException extends RuntimeException {

    private final HttpStatus status;

    private MailSendingException(HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }

    /** Account is suspended / restricted from external sending. */
    public static MailSendingException restricted(String message) {
        return new MailSendingException(HttpStatus.FORBIDDEN, message, null);
    }

    /** Recipient address is blocked (hard bounce / complaint). */
    public static MailSendingException recipientBlocked(String message) {
        return new MailSendingException(HttpStatus.UNPROCESSABLE_ENTITY, message, null);
    }

    /** Bad address, missing attachment, attachment too large, ... */
    public static MailSendingException invalid(String message) {
        return new MailSendingException(HttpStatus.BAD_REQUEST, message, null);
    }

    /** SES / R2 failed. Details are logged, the user only sees a generic message. */
    public static MailSendingException providerFailure(String message, Throwable cause) {
        return new MailSendingException(HttpStatus.BAD_GATEWAY, message, cause);
    }
}