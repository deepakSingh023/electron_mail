package com.example.mail.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(
        name = "ses_events",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_ses_event_sns_message",
                        columnNames = "sns_message_id"
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SesEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "sns_message_id", nullable = false)
    private String snsMessageId;

    private String sesMessageId;

    private String recipientEmail;

    @Column(nullable = false)
    private String eventType;

    private Instant eventTimestamp;

    @Column(columnDefinition = "TEXT")
    private String eventPayload;

    private Instant receivedAt;
}