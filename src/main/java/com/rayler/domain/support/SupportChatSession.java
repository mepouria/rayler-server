package com.rayler.domain.support;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*; import java.time.Instant;
@Entity @Table(name="support_chat_sessions",indexes=@Index(name="ix_chat_sessions_status",columnList="status,created_at"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class SupportChatSession extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="support_chat_sessions_seq") @SequenceGenerator(name="support_chat_sessions_seq",sequenceName="support_chat_sessions_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="account_id",nullable=false) private Long accountId;
 @Column(nullable=false,length=16) @Builder.Default private String status="open";
 @Column(name="assigned_admin_id") private Long assignedAdminId;
 @Column(name="pinned",nullable=false) @Builder.Default private boolean pinned=false;
 @Column(name="last_message_at") private Instant lastMessageAt;
 @PrePersist @PreUpdate void id(){if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
