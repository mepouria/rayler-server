package com.rayler.domain.payment;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "product_discounts")
@Getter @Setter @Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ProductDiscount extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "percent_off")
    private Integer percentOff;

    @Column(name = "amount_off")
    private Long amountOff;

    @Column(name = "scope_type", nullable = false, length = 16)
    @Builder.Default private String scopeType = "all";

    /** Newline-separated product codes. Empty for scope_type=all. */
    @Column(name = "product_codes", columnDefinition = "TEXT")
    private String productCodes;

    /** Newline-separated database user IDs; empty means no inclusion restriction. */
    @Column(name = "allowed_user_ids", columnDefinition = "TEXT")
    private String allowedUserIds;

    /** Newline-separated database user IDs excluded from the campaign. */
    @Column(name = "excluded_user_ids", columnDefinition = "TEXT")
    private String excludedUserIds;

    @Column(name = "badge_note", length = 12)
    private String badgeNote;

    @Column(name = "starts_at")
    private Instant startsAt;

    @Column(name = "ends_at")
    private Instant endsAt;

    @Column(nullable = false)
    @Builder.Default private boolean active = true;

    @Column(name = "created_by_admin_id")
    private Long createdByAdminId;
}
