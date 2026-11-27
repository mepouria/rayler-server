package com.rayler.domain.review;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*;
@Entity @Table(name="product_reviews",uniqueConstraints=@UniqueConstraint(name="uq_product_review_user",columnNames={"product_id","user_id"}),indexes=@Index(name="ix_product_reviews_product_status",columnList="product_id,status,created_at"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class ProductReview extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="product_reviews_seq") @SequenceGenerator(name="product_reviews_seq",sequenceName="product_reviews_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="product_id",nullable=false) private Long productId;
 @Column(name="user_id",nullable=false) private Long userId;
 /** Star ratings were removed; kept nullable for legacy rows only. */ @Column private Integer rating;
 @Column(length=120) private String title;
 @Column(nullable=false,length=2000) private String body;
 @Column(nullable=false,length=16) @Builder.Default private String status="published";
 @PrePersist @PreUpdate void ensureExternalId(){if(externalId==null||externalId.isBlank()) externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
