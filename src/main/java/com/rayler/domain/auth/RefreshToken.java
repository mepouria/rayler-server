package com.rayler.domain.auth;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

@Entity
@Table(name = "auth_refresh_tokens", indexes = @Index(name = "ix_refresh_token_user", columnList = "user_id"))
@Getter @Setter @Builder @NoArgsConstructor(access = AccessLevel.PROTECTED) @AllArgsConstructor
public class RefreshToken {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "auth_refresh_tokens_seq")
    @SequenceGenerator(name = "auth_refresh_tokens_seq", sequenceName = "auth_refresh_tokens_seq", allocationSize = 50)
    private Long id;
    @Column(name = "user_id", nullable = false) private Long userId;
    @Column(name = "token_hash", nullable = false, unique = true, length = 64) private String tokenHash;
    @Column(name = "expires_at", nullable = false) private Instant expiresAt;
    @Column(name = "revoked_at") private Instant revokedAt;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @PrePersist void beforeInsert() { if (createdAt == null) createdAt = Instant.now(); }
}
