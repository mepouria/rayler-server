package com.rayler.domain.notification;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface UserNotificationRepository extends JpaRepository<UserNotification, Long> {

    List<UserNotification> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    long countByUserIdAndReadAtIsNull(Long userId);

    Optional<UserNotification> findByExternalIdAndUserId(String externalId, Long userId);

    boolean existsByDedupeKey(String dedupeKey);

    @Query("select case when count(n) > 0 then true else false end from UserNotification n " +
            "where n.userId = :userId and n.dedupeKey = :dedupeKey")
    boolean existsByUserIdAndDedupeKey(@Param("userId") Long userId,
                                       @Param("dedupeKey") String dedupeKey);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update UserNotification n set n.readAt = :at where n.userId = :userId and n.readAt is null")
    int markAllReadByUserId(@Param("userId") Long userId, @Param("at") Instant at);
}
