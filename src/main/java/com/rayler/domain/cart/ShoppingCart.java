package com.rayler.domain.cart;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*;
@Entity @Table(name="shopping_carts",uniqueConstraints=@UniqueConstraint(name="uq_cart_user",columnNames="user_id"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class ShoppingCart extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="shopping_carts_seq") @SequenceGenerator(name="shopping_carts_seq",sequenceName="shopping_carts_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="user_id",nullable=false,unique=true) private Long userId;
 @PrePersist @PreUpdate void id(){if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
