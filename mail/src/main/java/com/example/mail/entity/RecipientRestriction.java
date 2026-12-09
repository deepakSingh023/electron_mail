package com.example.mail.entity;


import com.example.mail.enums.RestrictionReason;
import com.example.mail.enums.RestrictionType;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(
        name = "recipient_restrictions",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_restricted_email",
                columnNames = "email"
        )
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RecipientRestriction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RestrictionType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RestrictionReason reason;

    private Instant createdAt;

    private Instant restrictedUntil;
}