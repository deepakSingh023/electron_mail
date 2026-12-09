package com.example.mail.service;

import com.example.mail.entity.UserAbuseProfile;
import com.example.mail.entity.UserSendingRestriction;
import com.example.mail.enums.UserRestrictionReason;
import com.example.mail.enums.UserRestrictionType;
import com.example.mail.repository.UserSendingRestrictionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

/**
 * Recomputes a user's abuse score and creates a sending restriction
 * when bounce / complaint rates cross the thresholds.
 * Must be called inside the caller's transaction.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AbuseEvaluationService {

    // Rates are only trusted after this many external recipients.
    private static final long MIN_SAMPLE = 10;

    private static final double WARN_BOUNCE_RATE = 0.05;      // 5%
    private static final double SUSPEND_BOUNCE_RATE = 0.10;   // 10%
    private static final double SUSPEND_COMPLAINT_RATE = 0.005; // 0.5%
    private static final long SUSPEND_MIN_COMPLAINTS = 2;
    private static final Duration SUSPENSION = Duration.ofDays(7);

    private final UserSendingRestrictionRepository restrictionRepository;

    public void evaluate(UserAbuseProfile p, Instant now) {

        long sent = p.getExternalRecipientsSent();

        double bounceRate = sent == 0 ? 0 : (double) p.getPermanentBounces() / sent;
        double complaintRate = sent == 0 ? 0 : (double) p.getComplaintsReceived() / sent;

        // 10% bounce -> 50 points, 1% complaints -> 50 points
        p.setAbuseScore((int) Math.min(100,
                Math.round(bounceRate * 500 + complaintRate * 5000)));
        p.setLastEvaluatedAt(now);

        boolean enoughData = sent >= MIN_SAMPLE;

        boolean suspendForComplaints =
                p.getComplaintsReceived() >= SUSPEND_MIN_COMPLAINTS
                        && complaintRate >= SUSPEND_COMPLAINT_RATE;

        boolean suspendForBounces =
                enoughData && bounceRate >= SUSPEND_BOUNCE_RATE;

        String details = String.format(Locale.ROOT,
                "recipients=%d permanentBounces=%d (%.1f%%) complaints=%d (%.2f%%) score=%d",
                sent, p.getPermanentBounces(), bounceRate * 100,
                p.getComplaintsReceived(), complaintRate * 100, p.getAbuseScore());

        if (suspendForComplaints || suspendForBounces) {
            apply(p.getUserId(), UserRestrictionType.SUSPENDED,
                    suspendForComplaints
                            ? UserRestrictionReason.HIGH_COMPLAINT_RATE
                            : UserRestrictionReason.HIGH_BOUNCE_RATE,
                    now.plus(SUSPENSION), details, now);
            return;
        }

        boolean warnForBounces = enoughData && bounceRate >= WARN_BOUNCE_RATE;
        boolean warnForComplaints = p.getComplaintsReceived() >= 1;

        if (warnForBounces || warnForComplaints) {
            apply(p.getUserId(), UserRestrictionType.WARNING,
                    warnForComplaints
                            ? UserRestrictionReason.HIGH_COMPLAINT_RATE
                            : UserRestrictionReason.HIGH_BOUNCE_RATE,
                    null, details, now);
        }
    }

    private void apply(String userId,
                       UserRestrictionType type,
                       UserRestrictionReason reason,
                       Instant until,
                       String details,
                       Instant now) {

        boolean alreadyActive = restrictionRepository
                .findByUserIdAndActiveTrueOrderByCreatedAtDesc(userId)
                .stream()
                .anyMatch(r -> r.getRestrictionType() == type
                        && (r.getRestrictedUntil() == null
                        || r.getRestrictedUntil().isAfter(now)));

        if (alreadyActive) {
            return;
        }

        restrictionRepository.save(
                UserSendingRestriction.builder()
                        .userId(userId)
                        .restrictionType(type)
                        .reason(reason)
                        .active(true)
                        .createdAt(now)
                        .restrictedUntil(until)
                        .details(details)
                        .build()
        );

        log.warn("User {} got {} restriction: {}", userId, type, details);
    }
}