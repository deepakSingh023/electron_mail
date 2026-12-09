package com.example.mail.entity;

import com.example.mail.enums.UserRestrictionReason;
import com.example.mail.enums.UserRestrictionType;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(
        name = "user_sending_restrictions",
        indexes = {
                @Index(
                        name = "idx_sending_restriction_user",
                        columnList = "user_id"
                ),
                @Index(
                        name = "idx_sending_restriction_active",
                        columnList = "active"
                )
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserSendingRestriction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(name = "user_id", nullable = false)
    private String userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserRestrictionType restrictionType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserRestrictionReason reason;

    @Column(nullable = false)
    private boolean active;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant restrictedUntil;

    private Instant liftedAt;

    @Column(columnDefinition = "TEXT")
    private String details;
}