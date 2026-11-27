package com.rayler.domain.launcher;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface LauncherLiveSessionRepository extends JpaRepository<LauncherLiveSession, Long> {
    Optional<LauncherLiveSession> findByInstanceId(String instanceId);
    Optional<LauncherLiveSession> findByInstanceIdAndUserId(String instanceId, Long userId);
    void deleteByInstanceIdAndUserId(String instanceId, Long userId);

    @Query("""
        select s.userId, u.username, u.displayName, u.email, s.launcherVersion, s.lastSeenAt
        from LauncherLiveSession s join User u on u.userId = s.userId
        where s.lastSeenAt >= :since
        order by s.lastSeenAt desc
        """)
    List<Object[]> findLiveUserRows(@Param("since") Instant since);

    @Query("""
        select s.userId, u.username, u.displayName, u.email, s.launcherVersion, s.lastSeenAt
        from LauncherLiveSession s join User u on u.userId = s.userId
        where s.launcherVersion = :version and s.lastSeenAt >= :since
        order by s.lastSeenAt desc
        """)
    List<Object[]> findLiveUserRowsByVersion(@Param("version") String version, @Param("since") Instant since);

    @Query("""
        select s.launcherVersion, count(distinct s.userId)
        from LauncherLiveSession s
        where s.lastSeenAt >= :since
        group by s.launcherVersion
        order by s.launcherVersion
        """)
    List<Object[]> countLiveUsersByVersion(@Param("since") Instant since);

    @Query("select count(distinct s.userId) from LauncherLiveSession s where s.lastSeenAt >= :since")
    long countLiveUsers(@Param("since") Instant since);

    /** Columns: version, userId, username, displayName, email, avatarUrl, lastSeenAt. */
    @Query("""
        select s.launcherVersion, s.userId, u.username, u.displayName, u.email, u.avatarUrl, s.lastSeenAt
        from LauncherLiveSession s join User u on u.userId = s.userId
        where s.lastSeenAt >= :since
        order by s.lastSeenAt desc
        """)
    List<Object[]> findLiveViewers(@Param("since") Instant since);
}
