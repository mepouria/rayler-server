package com.rayler.domain.admin;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "admin_audit_events", indexes = {
        @Index(name = "ix_admin_audit_created_at", columnList = "created_at"),
        @Index(name = "ix_admin_audit_action", columnList = "action"),
        @Index(name = "ix_admin_audit_target", columnList = "target_type,target_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class AdminAuditEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "admin_audit_events_seq")
    @SequenceGenerator(name = "admin_audit_events_seq", sequenceName = "admin_audit_events_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", nullable = false, unique = true, length = 32)
    @Builder.Default
    private String externalId = UUID.randomUUID().toString().replace("-", "");

    @Column(name = "actor_type", nullable = false, length = 16)
    @Builder.Default
    private String actorType = "admin";

    @Column(name = "actor_id", length = 64)
    private String actorId;

    @Column(nullable = false, length = 64)
    private String action;

    @Column(name = "target_type", nullable = false, length = 32)
    private String targetType;

    @Column(name = "target_id", length = 64)
    private String targetId;

    @Column(name = "details_json", columnDefinition = "TEXT")
    private String detailsJson;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void beforeInsert() {
        if (externalId == null || externalId.isBlank()) externalId = UUID.randomUUID().toString().replace("-", "");
        if (createdAt == null) createdAt = Instant.now();
    }
}
