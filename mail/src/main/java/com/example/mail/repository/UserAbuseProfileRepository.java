package com.example.mail.repository;

import com.example.mail.entity.UserAbuseProfile;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.time.Instant;
import java.util.Optional;

public interface UserAbuseProfileRepository
        extends JpaRepository<UserAbuseProfile, String> {

    Optional<UserAbuseProfile> findByUserId(String userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<UserAbuseProfile> findForUpdateByUserId(String userId);
}