package com.example.mail.controller;


import com.example.mail.dto.*;
import com.example.mail.service.MailService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;


@RequiredArgsConstructor
@RestController
@RequestMapping("/api/request")
public class MailController {

    private final MailService mailService;



    @PostMapping("/send")
    public ResponseEntity<Void> sendMail(
            @Valid @RequestBody SendMail mail,
            Authentication authentication
            ){

        String userId = authentication.getName();

        mailService.sendMail(mail,userId);

        return ResponseEntity.accepted().build();
    }

    @GetMapping("/get_key")
    public ResponseEntity<PublicKey> getPublicKey(
            @RequestParam String email
    ){

        PublicKey key = mailService.getPublicKey(email);

        return ResponseEntity.ok(key);
    }

    @GetMapping("/get_mails")
    public ResponseEntity<EmailPageResponse> getMails(
            Authentication authentication,
            @RequestBody EmailCursor cursor
            ){

        EmailPageResponse emailResponseList = mailService.getEmails(authentication.getName(),cursor);

        return ResponseEntity.ok(emailResponseList);
    }
}
