package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Append-only log of XP / rank-point grants. Powers the tiny "salted" XP toasts
 * (polled or pushed via SSE) and guards one-shot awards with a unique source key.
 */
@Entity
@Table(name = "arena_xp_events",
        uniqueConstraints = @UniqueConstraint(name = "uk_arena_xp_event_source", columnNames = {"user_id", "source_key"}),
        indexes = {
                @Index(name = "idx_arena_xp_events_user", columnList = "user_id, id"),
                @Index(name = "idx_arena_xp_events_created", columnList = "created_at")
        })
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class XpEventLog extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "arena_xp_event_seq")
    @SequenceGenerator(name = "arena_xp_event_seq", sequenceName = "arena_xp_event_seq", allocationSize = 50)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** Human readable source: comment_like, purchase, daily_login, task:xxx, badge:yyy ... */
    @Column(name = "source", nullable = false, length = 64)
    private String source;

    /** Dedupe key - identical (user, source_key) pairs are rejected by the unique constraint. */
    @Column(name = "source_key", nullable = false, length = 160)
    private String sourceKey;

    @Column(nullable = false)
    @Builder.Default
    private int xp = 0;

    @Column(nullable = false)
    @Builder.Default
    private int rp = 0;

    /** Optional short Persian reason rendered inside the XP toast. */
    @Column(length = 140)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }
}
