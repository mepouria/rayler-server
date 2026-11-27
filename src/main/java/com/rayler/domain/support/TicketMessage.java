package com.rayler.domain.support;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*;
@Entity @Table(name="ticket_messages",indexes=@Index(name="ix_ticket_messages_ticket",columnList="ticket_id,created_at"))
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class TicketMessage extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="ticket_messages_seq") @SequenceGenerator(name="ticket_messages_seq",sequenceName="ticket_messages_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="ticket_id",nullable=false) private Long ticketId;
 @Column(name="author_user_id",nullable=false) private Long authorUserId;
 @Column(nullable=false) @Builder.Default private boolean staffReply=false;
 @Column(nullable=false,columnDefinition="TEXT") private String body;
 /** Optional attachment (image or file) stored in managed media storage. */
 @Column(name="attachment_url",length=512) private String attachmentUrl;
 @Column(name="attachment_name",length=255) private String attachmentName;
 @Column(name="attachment_type",length=64) private String attachmentType;
 @PrePersist @PreUpdate void id(){if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");}
}
