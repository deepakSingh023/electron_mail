package com.example.mail.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(
        name = "user_abuse_profiles",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_abuse_profile_user",
                columnNames = "user_id"
        )
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserAbuseProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Column(nullable = false)
    @Builder.Default
    private long externalEmailsSent = 0;

    @Column(nullable = false)
    @Builder.Default
    private long externalRecipientsSent = 0;

    @Column(nullable = false)
    @Builder.Default
    private long complaintsReceived = 0;

    @Column(nullable = false)
    @Builder.Default
    private long permanentBounces = 0;

    @Column(nullable = false)
    @Builder.Default
    private long transientBounces = 0;

    @Column(nullable = false)
    @Builder.Default
    private int abuseScore = 0;

    private Instant lastComplaintAt;

    private Instant lastEvaluatedAt;
}