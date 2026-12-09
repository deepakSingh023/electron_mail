package com.example.mail.repository;

import com.example.mail.entity.SesEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SesEventRepository
        extends JpaRepository<SesEvent, String> {

    boolean existsBySnsMessageId(String snsMessageId);
}