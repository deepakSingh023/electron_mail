package com.example.mail.entity;

import com.example.mail.enums.DeliveryStatus;
import com.example.mail.enums.RecipientType;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(
        name = "mail_deliveries",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_mail_recipient",
                        columnNames = {"mail_id", "recipient_email"}
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MailDelivery {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false)
    private String mailId;

    @Column(nullable = false)
    private String recipientEmail;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RecipientType recipientType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DeliveryStatus status;

    private String bounceType;

    private String bounceSubType;

    @Column(columnDefinition = "TEXT")
    private String diagnosticMessage;

    private Instant submittedAt;

    private Instant deliveredAt;

    private Instant lastEventAt;

    private Instant retryAfter;
}