package com.example.mail.repository;

import com.example.mail.dto.EmailResponse;
import com.example.mail.entity.Mail;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface MailRepository extends JpaRepository<Mail , String> {


    @Query("""
      SELECT COUNT(m)
      FROM Mail m
      WHERE m.userId = :userId
      AND m.created_at >= :start
      AND m.created_at < :end
    """)
    long countEmailsSentToday(
            @Param("userId") String userId,
            @Param("start") Instant start,
            @Param("end") Instant end
    );
    @Query(value = """
        SELECT *
        FROM mail
        WHERE receiver_id = :userId
        ORDER BY created_at DESC, id DESC
        LIMIT 11
        """, nativeQuery = true)
    List<Mail> getTop10Emails(
            @Param("userId") String userId
    );


    @Query(value = """
        SELECT *
        FROM mail
        WHERE receiver_id = :userId
        AND (
            created_at < :cursorDate
            OR (created_at = :cursorDate AND id < :cursorId)
        )
        ORDER BY created_at DESC, id DESC
        LIMIT 11
        """, nativeQuery = true)
    List<Mail> getNext10Emails(
            @Param("userId") String userId,
            @Param("cursorDate") Instant cursorDate,
            @Param("cursorId") String cursorId
    );

    boolean existsBySesMessageId(String sesMessageId);



}
