package com.rayler.domain.support;
import com.rayler.common.base.BaseEntity; import jakarta.persistence.*; import lombok.*;
@Entity @Table(name="support_tickets",indexes={@Index(name="ix_support_tickets_owner_status",columnList="owner_user_id,status,created_at"),@Index(name="ix_support_tickets_status",columnList="status,updated_at")})
@Getter @Setter @Builder @NoArgsConstructor(access=AccessLevel.PROTECTED) @AllArgsConstructor
public class SupportTicket extends BaseEntity {
 @Id @GeneratedValue(strategy=GenerationType.SEQUENCE,generator="support_tickets_seq") @SequenceGenerator(name="support_tickets_seq",sequenceName="support_tickets_seq",allocationSize=50) private Long id;
 @Column(name="external_id",unique=true,length=32) private String externalId;
 @Column(name="ticket_number",unique=true,length=20) private String ticketNumber;
 @Column(name="owner_user_id",nullable=false) private Long ownerUserId;
 @Column(name="assigned_admin_id") private Long assignedAdminId;
 @Column(name="pinned",nullable=false) @Builder.Default private boolean pinned=false;
 @Column(nullable=false,length=140) private String subject;
 @Column(nullable=false,length=32) @Builder.Default private String department="general";
 @Column(nullable=false,length=16) @Builder.Default private String priority="normal";
 @Column(nullable=false,length=20) @Builder.Default private String status="open";
 @Column(name="last_message_at") private java.time.Instant lastMessageAt;
 @PrePersist @PreUpdate void id(){if(externalId==null||externalId.isBlank())externalId=java.util.UUID.randomUUID().toString().replace("-","");if(ticketNumber==null||ticketNumber.isBlank())ticketNumber="RY-"+java.util.UUID.randomUUID().toString().replace("-","").substring(0,10).toUpperCase();if(lastMessageAt==null)lastMessageAt=java.time.Instant.now();}
}
