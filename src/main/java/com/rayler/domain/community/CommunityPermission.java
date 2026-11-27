package com.rayler.domain.community;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*;
/** Per-user community posting toggle. Missing row means default policy applies (admin, or purchased users). updatedAt lives in BaseEntity. */
@Entity @Table(name="community_permissions",uniqueConstraints=@UniqueConstraint(name="uq_community_permissions_user",columnNames="user_id"),indexes=@Index(name="ix_community_permissions_user",columnList="user_id"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class CommunityPermission extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="community_permissions_seq") @SequenceGenerator(name="community_permissions_seq",sequenceName="community_permissions_seq",allocationSize=50) private Long id;
 @Column(name="user_id",nullable=false) private Long userId;
 @Column(name="posting_allowed",nullable=false) @Builder.Default private boolean postingAllowed=true;
 @Column(name="updated_by") private Long updatedBy;
}
