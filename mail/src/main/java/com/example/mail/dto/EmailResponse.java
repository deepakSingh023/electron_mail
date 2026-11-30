package com.example.mail.dto;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.List;

public record EmailResponse(
   String mailId,

   String userId,

   String user_mail,

   String receiver_mail,

   String ccMail,

   String subject,

   String content,

   List<String> attachment,

   Instant created_at

) {
}
