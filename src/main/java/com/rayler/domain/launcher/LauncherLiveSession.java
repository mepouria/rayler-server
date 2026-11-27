package com.rayler.domain.launcher;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Presence of one running Rayler Launcher process. Counts are grouped by release version. */
@Entity
@Table(name = "launcher_live_sessions", uniqueConstraints = {
        @UniqueConstraint(name = "uk_launcher_live_instance", columnNames = "instance_id")
}, indexes = {
        @Index(name = "ix_launcher_live_seen", columnList = "last_seen_at"),
        @Index(name = "ix_launcher_live_version_seen", columnList = "launcher_version,last_seen_at")
})
@Getter
@Setter
@NoArgsConstructor
public class LauncherLiveSession extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "launcher_live_sessions_seq_gen")
    @SequenceGenerator(name = "launcher_live_sessions_seq_gen", sequenceName = "launcher_live_sessions_seq", allocationSize = 50)
    private Long id;

    @Column(name = "instance_id", nullable = false, length = 64)
    private String instanceId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "launcher_version", nullable = false, length = 32)
    private String launcherVersion;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;
}
