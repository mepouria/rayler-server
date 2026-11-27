package com.rayler.domain.community;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*;
@Entity @Table(name="community_categories",uniqueConstraints=@UniqueConstraint(name="uq_community_category_slug",columnNames="slug"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class CommunityCategory extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="community_categories_seq") @SequenceGenerator(name="community_categories_seq",sequenceName="community_categories_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(nullable=false,unique=true,length=64) private String slug;
 @Column(name="name_fa",nullable=false,length=100) private String nameFa;
 @Column(name="name_en",nullable=false,length=100) private String nameEn;
 @Column(length=500) private String description;
 @Column(name="icon_key",length=40) private String iconKey;
 @Column(name="accent_color",length=24) @Builder.Default private String accentColor="#718096";
 @Column(name="is_active",nullable=false) @Builder.Default private boolean active=true;
 @Column(name="sort_order",nullable=false) @Builder.Default private int sortOrder=0;
 @PrePersist @PreUpdate void id(){if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
