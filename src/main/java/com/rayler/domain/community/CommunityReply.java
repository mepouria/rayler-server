package com.rayler.domain.community;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*;
@Entity @Table(name="community_replies",indexes=@Index(name="ix_community_replies_thread",columnList="thread_id,created_at"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class CommunityReply extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="community_replies_seq") @SequenceGenerator(name="community_replies_seq",sequenceName="community_replies_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="thread_id",nullable=false) private Long threadId;
 @Column(name="author_user_id",nullable=false) private Long authorUserId;
 @Column(name="parent_reply_id") private Long parentReplyId;
 @Column(nullable=false,columnDefinition="TEXT") private String body;
 @Column(nullable=false,length=16) @Builder.Default private String status="published";
 @PrePersist @PreUpdate void id(){if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
