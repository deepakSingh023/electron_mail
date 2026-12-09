package com.example.mail.repository;

import com.example.mail.entity.MailDelivery;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MailDeliveryRepository
        extends JpaRepository<MailDelivery, String> {

    Optional<MailDelivery> findByMailIdAndRecipientEmail(
            String mailId,
            String recipientEmail
    );

    List<MailDelivery> findByMailId(String mailId);
}