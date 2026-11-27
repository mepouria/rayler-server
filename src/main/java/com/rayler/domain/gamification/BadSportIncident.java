package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * One profanity / rudeness incident. Strikes accumulate on the user and escalate:
 * warning -> 1 week -> 1 month -> permanent bad sport.
 */
@Entity
@Table(name = "arena_badsport_incidents", indexes = @Index(name = "idx_badsport_user", columnList = "user_id"))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class BadSportIncident extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** auto | manual */
    @Column(nullable = false, length = 16)
    @Builder.Default
    private String source = "auto";

    /** What triggered the strike (matched word context / admin note). */
    @Column(length = 300)
    private String reason;

    /** The resulting action: warning | week | month | permanent | removed | none. */
    @Column(nullable = false, length = 16)
    @Builder.Default
    private String action = "warning";

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "created_by_admin_id")
    private Long createdByAdminId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }
}
