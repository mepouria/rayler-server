package com.rayler.domain.payment;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*; import java.time.Instant;
@Entity @Table(name="discount_codes",uniqueConstraints=@UniqueConstraint(name="uq_discount_codes_code",columnNames="code"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class DiscountCode extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(nullable=false,unique=true,length=32) private String code;
 /** Percentage discount (0-100); used when amountOff is null. */
 @Column(name="percent_off") private Integer percentOff;
 /** Fixed amount discount in the order currency; wins over percentOff when set. */
 @Column(name="amount_off") private Long amountOff;
 @Column(nullable=false,length=8) @Builder.Default private String currency="IRR";
 @Column(name="min_amount") private Long minAmount;
 @Column(name="max_uses") private Integer maxUses;
 @Column(name="used_count",nullable=false) @Builder.Default private int usedCount=0;
 @Column(name="expires_at") private Instant expiresAt;
 @Column(nullable=false) @Builder.Default private boolean active=true;
 @Column(name="created_by_admin_id") private Long createdByAdminId;
 @Column(name="created_by_admin",length=64) private String createdByAdmin;
 @Column(name="note",length=255) private String note;
 /** Newline-separated normalized Iranian mobile numbers allowed to redeem this code. Empty means unrestricted. */
 @Column(name="allowed_phones", columnDefinition="TEXT") private String allowedPhones;
 /** Newline-separated product codes allowed for this code. Empty means all products. */
 @Column(name="allowed_product_codes", columnDefinition="TEXT") private String allowedProductCodes;
 /** Internal user-id allowlist used for automatically granted reward coupons. */
 @Column(name="allowed_user_ids", columnDefinition="TEXT") private String allowedUserIds;
}
