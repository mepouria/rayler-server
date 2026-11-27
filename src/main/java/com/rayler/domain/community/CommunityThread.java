package com.rayler.domain.community;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*;
@Entity @Table(name="community_threads",indexes={@Index(name="ix_community_threads_status_created",columnList="status,created_at"),@Index(name="ix_community_threads_category",columnList="category_id,status"),@Index(name="ix_community_threads_product",columnList="product_id")})
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class CommunityThread extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="community_threads_seq") @SequenceGenerator(name="community_threads_seq",sequenceName="community_threads_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="category_id",nullable=false) private Long categoryId;
 @Column(name="author_user_id",nullable=false) private Long authorUserId;
 @Column(nullable=false,length=160) private String title;
 @Column(nullable=false,columnDefinition="TEXT") private String body;
 @Column(nullable=false,length=16) @Builder.Default private String status="open";
 @Column(nullable=false) @Builder.Default private boolean pinned=false;
 @Column(name="views_count",nullable=false) @Builder.Default private long viewsCount=0;
 /** Optional product this thread is about (posting about a product requires having bought it). */
 @Column(name="product_id") private Long productId;
 /** GitHub-style stars awarded by trusted community members. */
 @Column(name="stars_count",nullable=false) @Builder.Default private long starsCount=0;
 @PrePersist @PreUpdate void id(){if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
