package com.rayler.domain.wallet;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/**
 * Wallet ledger entry. Amounts are always positive; the direction is implied by
 * the type (charge/admin_credit add, purchase/withdrawal subtract).
 */
@Entity
@Table(name = "wallet_transactions",
        indexes = {
                @Index(name = "idx_wallet_tx_user", columnList = "user_id, id"),
                @Index(name = "idx_wallet_tx_status", columnList = "status")
        })
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class WalletTransaction extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "wallet_tx_seq")
    @SequenceGenerator(name = "wallet_tx_seq", sequenceName = "wallet_tx_seq", allocationSize = 50)
    private Long id;

    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** charge | purchase | withdrawal | refund | admin_adjust */
    @Column(nullable = false, length = 24)
    private String type;

    /** pending | completed | failed | cancelled */
    @Column(nullable = false, length = 16)
    @Builder.Default
    private String status = "completed";

    /** Positive amount in Rial. */
    @Column(nullable = false)
    private long amount;

    @Column(length = 300)
    private String description;

    /** order | ticket | payment | admin | topup */
    @Column(name = "reference_type", length = 24)
    private String referenceType;

    @Column(name = "reference_id", length = 64)
    private String referenceId;

    @Column(name = "created_by_admin_id")
    private Long createdByAdminId;

    @Column(name = "completed_at")
    private Instant completedAt;
}
