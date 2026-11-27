package com.rayler.domain.cart;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*;
@Entity @Table(name="cart_items",uniqueConstraints=@UniqueConstraint(name="uq_cart_plan",columnNames={"cart_id","plan_id"}),indexes=@Index(name="ix_cart_items_cart",columnList="cart_id"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class CartItem extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="cart_items_seq") @SequenceGenerator(name="cart_items_seq",sequenceName="cart_items_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="cart_id",nullable=false) private Long cartId;
 @Column(name="plan_id",nullable=false) private Long planId;
 @Column(nullable=false) @Builder.Default private int quantity=1;
 @PrePersist @PreUpdate void id(){if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
