package com.example.mail.controller;


import com.example.mail.dto.*;
import com.example.mail.service.MailService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;



@RestController
@RequiredArgsConstructor
@RequestMapping("/api/request")
public class MailController {

    private final MailService mailService;

    @PostMapping("/send")
    public ResponseEntity<Void> sendMail(
            @Valid @RequestBody SendMail mail,
            Authentication authentication
    ) {
        mailService.sendMail(mail, authentication.getName());

        return ResponseEntity.accepted().build();
    }

    @GetMapping("/get_key")
    public ResponseEntity<PublicKey> getPublicKey(
            @RequestParam String email
    ) {
        return ResponseEntity.ok(mailService.getPublicKey(email));
    }

    @GetMapping("/inbox")
    public ResponseEntity<EmailPageResponse> getMails(
            Authentication authentication,
            @ModelAttribute EmailCursor cursor
    ) {
        return ResponseEntity.ok(
                mailService.getEmails(authentication.getName(), cursor)
        );
    }

    @GetMapping("/sent")
    public ResponseEntity<EmailPageResponse> getSendMails(
            Authentication authentication,
            @ModelAttribute EmailCursor cursor
    ) {
        return ResponseEntity.ok(
                mailService.getSendMail(authentication.getName(), cursor)
        );
    }

    @GetMapping("/cc")
    public ResponseEntity<EmailPageResponse> getCcMails(
            Authentication authentication,
            @ModelAttribute EmailCursor cursor
    ) {
        return ResponseEntity.ok(
                mailService.getCcMail(authentication.getName(), cursor)
        );
    }

    @GetMapping("/{mailId}")
    public ResponseEntity<EmailResponse> getSingleMail(
            Authentication authentication,
            @PathVariable String mailId
    ) {
        return ResponseEntity.ok(
                mailService.getSingleMail(mailId, authentication.getName())
        );
    }
}
