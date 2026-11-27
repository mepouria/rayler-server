package com.rayler.domain.notification;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@EntityListeners(ExternalIdListener.class)
@Table(name = "user_notifications", indexes = {
        @Index(name = "idx_user_notifications_user_created", columnList = "user_id,created_at"),
        @Index(name = "idx_user_notifications_user_read", columnList = "user_id,read_at")
})
@Getter @Setter @Builder @NoArgsConstructor(access = AccessLevel.PROTECTED) @AllArgsConstructor
public class UserNotification extends BaseEntity {
    @Id @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "user_notifications_seq")
    @SequenceGenerator(name = "user_notifications_seq", sequenceName = "user_notifications_seq", allocationSize = 50)
    private Long id;
    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Column(name = "event_type", nullable = false, length = 48)
    private String eventType;
    @Column(nullable = false, length = 180)
    private String title;
    @Column(nullable = false, length = 4000)
    private String body;
    @Column(name = "action_url", length = 512)
    private String actionUrl;
    @Column(name = "dedupe_key", unique = true, length = 160)
    private String dedupeKey;
    @Column(name = "read_at")
    private Instant readAt;
}
