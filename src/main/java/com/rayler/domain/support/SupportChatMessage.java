package com.rayler.domain.support;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*;
@Entity @Table(name="support_chat_messages",indexes=@Index(name="ix_chat_messages_session",columnList="session_id,id"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class SupportChatMessage extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="support_chat_messages_seq") @SequenceGenerator(name="support_chat_messages_seq",sequenceName="support_chat_messages_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="session_id",nullable=false) private Long sessionId;
 @Column(name="sender_user_id",nullable=false) private Long senderUserId;
 @Column(name="sender_type",nullable=false,length=16) @Builder.Default private String senderType="user";
 @Column(nullable=false,columnDefinition="TEXT") private String body;
 @Column(name="attachment_url",length=512) private String attachmentUrl;
 @Column(name="attachment_name",length=255) private String attachmentName;
 @Column(name="attachment_type",length=64) private String attachmentType;
 @Column(name="attachment_size") private Long attachmentSize;
 @PrePersist @PreUpdate void id(){if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
