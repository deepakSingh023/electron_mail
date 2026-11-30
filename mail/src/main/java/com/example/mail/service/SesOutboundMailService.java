package com.example.mail.service;


import com.example.mail.dto.SendMail;
import com.example.mail.entity.User;
import com.example.mail.exception_handling.exception.UserDoesntExist;
import com.example.mail.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.*;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SesOutboundMailService {

    private final SesV2Client sesV2Client;
    private final UserRepository userRepository;

    public void send(
            SendMail data,
            String senderId,
            boolean sendToRecipient,
            boolean sendToCc
    ) {

        User sender = userRepository.findById(senderId)
                .orElseThrow(() ->
                        new UserDoesntExist("Sender not found"));

        List<String> recipients = new ArrayList<>();

        if (sendToRecipient) {
            recipients.add(data.recipientEmail());
        }

        if (sendToCc
                && data.ccMail() != null
                && !data.ccMail().isBlank()) {
            recipients.add(data.ccMail());
        }

        if (recipients.isEmpty()) {
            return;
        }

        Destination destination = Destination.builder()
                .toAddresses(recipients)
                .build();

        Content subject = Content.builder()
                .data(data.subject())
                .build();

        Content bodyContent = Content.builder()
                .data(data.content())
                .build();

        Body body = Body.builder()
                .text(bodyContent)
                .build();

        Message message = Message.builder()
                .subject(subject)
                .body(body)
                .build();

        SendEmailRequest request = SendEmailRequest.builder()
                .fromEmailAddress(sender.getEmail())
                .destination(destination)
                .content(EmailContent.builder()
                        .simple(message)
                        .build())
                .build();

        sesV2Client.sendEmail(request);
    }
}