package com.rayler.domain.payment;
import jakarta.persistence.*; import lombok.*; import java.time.Instant;
@Entity @Table(name="orders", uniqueConstraints=@UniqueConstraint(name="uq_orders_idempotency", columnNames="idempotency_key"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class Order {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="orders_seq") @SequenceGenerator(name="orders_seq",sequenceName="orders_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="account_id",nullable=false) private Long accountId;
 @Column(nullable=false,length=16) @Builder.Default private String status="pending";
 @Column(nullable=false,length=8) @Builder.Default private String currency="IRR";
 @Column(name="total_amount",nullable=false) private long totalAmount;
 @Column(name="idempotency_key",unique=true,length=64) private String idempotencyKey;
 @Column(name="discount_code",length=32) private String discountCode;
 @Column(name="discount_amount") @Builder.Default private long discountAmount=0;
 @Column(name="product_discount_amount", nullable=false) @Builder.Default private long productDiscountAmount=0;
 @Column(name="original_amount") private Long originalAmount;
 @Column(name="created_at",nullable=false) private Instant createdAt;
 @Column(name="paid_at") private Instant paidAt;
 @PrePersist void init(){if(createdAt==null)createdAt=Instant.now();if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
 @PreUpdate void ensureExternalId(){if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
