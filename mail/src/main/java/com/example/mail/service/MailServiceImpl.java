package com.example.mail.service;


import com.example.mail.dto.*;
import com.example.mail.entity.Mail;
import com.example.mail.entity.User;
import com.example.mail.exception_handling.exception.EmailSendingLimitReached;
import com.example.mail.exception_handling.exception.MailDoesntExist;
import com.example.mail.exception_handling.exception.UserDoesntExist;
import com.example.mail.repository.MailRepository;
import com.example.mail.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class MailServiceImpl implements MailService {

    private final UserRepository userRepository;
    private final MailRepository mailRepository;
    private final SesOutboundMailService sesOutboundMailService;

    @Transactional
    @Override
    public void sendMail(SendMail data, String senderId) {

        User sender = userRepository.findById(senderId)
                .orElseThrow(() ->
                        new UserDoesntExist("Sender not found"));

        Instant now = Instant.now();

        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        Instant start = today.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant end = today.plusDays(1)
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant();

        long emailsSent = mailRepository.countEmailsSentToday(
                sender.getId(), start, end
        );

        if (emailsSent >= 5) {
            throw new EmailSendingLimitReached(
                    "Daily email sending limit reached. Maximum 5 emails per day."
            );
        }

        User receiver = findInternalUser(data.recipientEmail());

        User ccUser = data.ccMail() == null || data.ccMail().isBlank()
                ? null
                : findInternalUser(data.ccMail());

        boolean externalTo = receiver == null;

        boolean externalCc = data.ccMail() != null
                && !data.ccMail().isBlank()
                && ccUser == null;

        Mail mail = Mail.builder()
                .userId(sender.getId())
                .user_mail(sender.getEmail())
                .receiverId(receiver != null ? receiver.getId() : null)
                .receiver_mail(data.recipientEmail())
                .ccId(ccUser != null ? ccUser.getId() : null)
                .ccMail(data.ccMail())
                .subject(data.subject())
                .content(data.content())
                .attachment(data.attachmentIds())
                .created_at(now)
                .build();

        Mail savedMail = mailRepository.save(mail);

        if (externalTo || externalCc) {
            sesOutboundMailService.send(
                    savedMail,
                    data,
                    externalTo,
                    externalCc
            );
        }
    }

    private User findInternalUser(String email) {
        if (email == null || !email.toLowerCase(Locale.ROOT)
                .endsWith("@electronmail.com")) {
            return null;
        }

        return userRepository.findByEmail(email)
                .orElseThrow(() ->
                        new UserDoesntExist("Internal recipient not found"));
    }


    @Override
    public PublicKey getPublicKey(String email){

        User receiver = userRepository.findByEmail(email)
                .orElseThrow(() -> new UserDoesntExist("Receiver doesn't exist"));

        return new PublicKey(receiver.getPublic_key());

    }

    @Override
    public EmailPageResponse getEmails(
            String userId,
            EmailCursor cursor
    ) {

        List<Mail> emails;

        if (cursor == null) {
            emails = mailRepository.getTop10Emails(userId);
        } else {
            emails = mailRepository.getNext10Emails(
                    userId,
                    cursor.createdAt(),
                    cursor.id()
            );
        }

        boolean hasMore = emails.size() > 10;

        if (hasMore) {
            emails = new ArrayList<>(emails.subList(0, 10));
        }

        List<EmailResponse> response = emails.stream()
                .map(this::mapToEmailResponse)
                .toList();

        EmailCursor nextCursor = null;

        if (!emails.isEmpty()) {
            Mail lastEmail = emails.get(emails.size() - 1);

            nextCursor = new EmailCursor(
                    lastEmail.getCreated_at(),
                    lastEmail.getId()
            );
        }

        return new EmailPageResponse(
                response,
                nextCursor,
                hasMore
        );
    }

    @Override
    public EmailPageResponse getSendMail(String userId , EmailCursor emailCursor){

        List<Mail> mails;

        if(emailCursor == null){
            mails =  mailRepository.getSendEmails(userId);
        }else{
            mails = mailRepository.get10MailByCursor(userId,emailCursor.id(),emailCursor.createdAt());
        }

        boolean hasMore = mails.size() > 10;

        if (hasMore) {
            mails = new ArrayList<>(mails.subList(0, 10));
        }

        List<EmailResponse> response = mails.stream()
                .map(this::mapToEmailResponse)
                .toList();

        EmailCursor nextCursor = null;

        if (!mails.isEmpty()) {
            Mail lastEmail = mails.get(mails.size() - 1);

            nextCursor = new EmailCursor(
                    lastEmail.getCreated_at(),
                    lastEmail.getId()
            );
        }

        return new EmailPageResponse(
                response,
                nextCursor,
                hasMore
        );
    }

    @Override
    public EmailPageResponse getCcMail(String userId , EmailCursor emailCursor){

        List<Mail> mails;

        if(emailCursor == null){
            mails =  mailRepository.getCcEmails(userId);
        }else{
            mails = mailRepository.get10CcMailByCursor(userId,emailCursor.id(),emailCursor.createdAt());
        }

        boolean hasMore = mails.size() > 10;

        if (hasMore) {
            mails = new ArrayList<>(mails.subList(0, 10));
        }

        List<EmailResponse> response = mails.stream()
                .map(this::mapToEmailResponse)
                .toList();

        EmailCursor nextCursor = null;

        if (!mails.isEmpty()) {
            Mail lastEmail = mails.get(mails.size() - 1);

            nextCursor = new EmailCursor(
                    lastEmail.getCreated_at(),
                    lastEmail.getId()
            );
        }

        return new EmailPageResponse(
                response,
                nextCursor,
                hasMore
        );

    }


    @Override
    public EmailResponse getSingleMail(String mailId, String userId) {

        Mail mail = mailRepository.findAccessibleMail(mailId, userId)
                .orElseThrow(() ->
                        new MailDoesntExist("Mail not found")
                );

        return mapToEmailResponse(mail);
    }

    private EmailResponse mapToEmailResponse(Mail mail) {
        return new EmailResponse(
                mail.getId(),
                mail.getUserId(),
                mail.getUser_mail(),
                mail.getReceiver_mail(),
                mail.getCcMail(),
                mail.getSubject(),
                mail.getContent(),
                mail.getAttachment(),
                mail.getCreated_at()
        );
    }



}
