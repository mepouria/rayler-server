package com.rayler.domain.payment;
import jakarta.persistence.*; import lombok.*;
@Entity @Table(name="order_items")
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class OrderItem {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="order_items_seq") @SequenceGenerator(name="order_items_seq",sequenceName="order_items_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="order_id",nullable=false) private Long orderId;
 @Column(name="plan_id",nullable=false) private Long planId;
 @Column(name="product_id",nullable=false) private Long productId;
 @Column(name="plan_key_snapshot",nullable=false,length=32) private String planKeySnapshot;
 @Column(name="price_amount",nullable=false) private long priceAmount;
 @Column(nullable=false,length=8) private String currency;
 @Column(name="duration_seconds") private Long durationSeconds;
 @Column(name="seat_quantity",nullable=false) private int seatQuantity;
 @Column(name="quantity",nullable=false) @Builder.Default private int quantity=1;
 @Column(name="cart_item_id") private Long cartItemId;
 @Column(name="features_json",nullable=false,columnDefinition="TEXT") private String featuresJson;
 @PrePersist @PreUpdate void initExternalId(){if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
