package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/** Minutes of product usage accumulated per user + product (from license heartbeats). */
@Entity
@Table(name = "arena_usage_stats",
        uniqueConstraints = @UniqueConstraint(name = "uk_arena_usage", columnNames = {"user_id", "product_code"}))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ProductUsageStat extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "product_code", nullable = false, length = 64)
    private String productCode;

    /** Total accumulated usage minutes. */
    @Column(name = "minutes_total", nullable = false)
    @Builder.Default
    private long minutesTotal = 0L;

    /** Last heartbeat seen (used to clamp increments). */
    @Column(name = "last_heartbeat_at")
    private java.time.Instant lastHeartbeatAt;
}
