package com.example.mail.service;

import com.example.mail.dto.*;

public interface MailService {

    void sendMail(SendMail data, String senderId);

    PublicKey getPublicKey(String email);

    EmailPageResponse getEmails(String userId, EmailCursor cursor);

    EmailPageResponse getSendMail(String userId, EmailCursor emailCursor);

    EmailPageResponse getCcMail(String userId, EmailCursor emailCursor);

    EmailResponse getSingleMail(String mailId, String userId);

}