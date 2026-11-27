package com.rayler.domain.product;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** One live process heartbeat per licensed activation. Stale rows are ignored by the query window. */
@Entity
@Table(name = "product_live_sessions", uniqueConstraints = {
        @UniqueConstraint(name = "uk_product_live_activation", columnNames = "activation_id")
}, indexes = {
        @Index(name = "ix_product_live_product_seen", columnList = "product_id,last_seen_at"),
        @Index(name = "ix_product_live_product_version_seen", columnList = "product_id,client_version,last_seen_at")
})
@Getter
@Setter
@NoArgsConstructor
public class ProductLiveSession extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "product_live_sessions_seq_gen")
    @SequenceGenerator(name = "product_live_sessions_seq_gen", sequenceName = "product_live_sessions_seq", allocationSize = 50)
    private Long id;

    @Column(name = "activation_id", nullable = false)
    private Long activationId;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "device_id", nullable = false)
    private Long deviceId;

    @Column(name = "client_version", nullable = false, length = 32)
    private String clientVersion;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;
}
