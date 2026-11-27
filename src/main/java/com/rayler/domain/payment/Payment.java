package com.rayler.domain.payment;
import jakarta.persistence.*; import lombok.*; import java.time.Instant;
@Entity @Table(name="payments",uniqueConstraints=@UniqueConstraint(name="uq_payment_provider_authority",columnNames={"provider","provider_authority"}),indexes=@Index(name="ix_payment_order",columnList="order_id"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class Payment {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="payments_seq") @SequenceGenerator(name="payments_seq",sequenceName="payments_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="order_id",nullable=false) private Long orderId;
 @Column(nullable=false,length=16) private String provider;
 @Column(name="provider_authority",length=128) private String providerAuthority;
 @Column(name="amount_minor",nullable=false) private long amountMinor;
 @Column(nullable=false,length=8) private String currency;
 @Column(nullable=false,length=16) @Builder.Default private String status="created";
 @Column(name="verified_at") private Instant verifiedAt;
 @Column(name="failure_code",length=64) private String failureCode;
 @Column(name="created_at",nullable=false) private Instant createdAt;
 @Column(name="paid_at") private Instant paidAt;
 @PrePersist @PreUpdate void init(){if(createdAt==null)createdAt=Instant.now();if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
