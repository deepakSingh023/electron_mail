package com.example.mail.repository;

import com.example.mail.entity.UserSendingRestriction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserSendingRestrictionRepository
        extends JpaRepository<UserSendingRestriction, String> {

    Optional<UserSendingRestriction>
    findFirstByUserIdAndActiveTrueOrderByCreatedAtDesc(String userId);

    List<UserSendingRestriction>
    findByUserIdOrderByCreatedAtDesc(String userId);

    List<UserSendingRestriction>
    findByUserIdAndActiveTrueOrderByCreatedAtDesc(String userId);
}