package com.rayler.domain.payment;
import jakarta.persistence.*; import lombok.*; import java.time.Instant;
@Entity @Table(name="license_key_deliveries",uniqueConstraints=@UniqueConstraint(name="uq_delivery_item_unit",columnNames={"order_item_id","unit_index"}),indexes=@Index(name="ix_delivery_order_account",columnList="order_id,account_id"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class LicenseKeyDelivery {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="license_key_deliveries_seq") @SequenceGenerator(name="license_key_deliveries_seq",sequenceName="license_key_deliveries_seq",allocationSize=50) private Long id;
 @Column(name="order_item_id",nullable=false) private Long orderItemId;
 @Column(name="license_id",nullable=false) private Long licenseId;
 @Column(name="order_id",nullable=false) private Long orderId;
 @Column(name="account_id",nullable=false) private Long accountId;
 @Column(name="encrypted_key",nullable=false,columnDefinition="TEXT") private String encryptedKey;
 @Column(name="unit_index",nullable=false) @Builder.Default private int unitIndex=1;
 @Column(name="created_at",nullable=false) private Instant createdAt;
 @PrePersist void init(){if(createdAt==null)createdAt=Instant.now();}
}
