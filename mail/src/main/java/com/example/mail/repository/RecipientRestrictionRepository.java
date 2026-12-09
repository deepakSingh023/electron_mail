package com.example.mail.repository;

import com.example.mail.entity.RecipientRestriction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface RecipientRestrictionRepository
        extends JpaRepository<RecipientRestriction, String> {

    Optional<RecipientRestriction> findByEmailAndActiveTrue(
            String email
    );

    Optional<RecipientRestriction> findByEmail(String email);
}