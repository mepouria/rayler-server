package com.rayler.domain.product;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ProductLiveSessionRepository extends JpaRepository<ProductLiveSession, Long> {

    Optional<ProductLiveSession> findByActivationId(Long activationId);

    long countByProductId(Long productId);

    void deleteByActivationId(Long activationId);

    /** Active identities for the admin live-usage drawer. */
    @Query("""
        select s.userId, u.username, u.displayName, u.email, s.clientVersion, s.lastSeenAt, s.deviceId
        from ProductLiveSession s join User u on u.userId = s.userId
        where s.productId = :productId and s.lastSeenAt >= :since
        order by s.lastSeenAt desc
        """)
    List<Object[]> findLiveUserRows(@Param("productId") Long productId, @Param("since") Instant since);

    @Query("""
        select s.userId, u.username, u.displayName, u.email, s.clientVersion, s.lastSeenAt, s.deviceId
        from ProductLiveSession s join User u on u.userId = s.userId
        where s.productId = :productId and s.clientVersion = :version and s.lastSeenAt >= :since
        order by s.lastSeenAt desc
        """)
    List<Object[]> findLiveUserRowsByVersion(@Param("productId") Long productId,
                                             @Param("version") String version,
                                             @Param("since") Instant since);

    @Query("""
        select s.clientVersion, count(distinct s.userId)
        from ProductLiveSession s
        where s.productId = :productId and s.lastSeenAt >= :since
        group by s.clientVersion
        order by s.clientVersion
        """)
    List<Object[]> countLiveUsersByProductAndVersion(@Param("productId") Long productId,
                                                      @Param("since") Instant since);

    @Query("""
        select count(distinct s.userId)
        from ProductLiveSession s
        where s.productId = :productId and s.lastSeenAt >= :since
        """)
    long countLiveUsersByProduct(@Param("productId") Long productId, @Param("since") Instant since);

    @Query("""
        select s.productId, count(distinct s.userId)
        from ProductLiveSession s
        where s.lastSeenAt >= :since
        group by s.productId
        """)
    List<Object[]> countLiveUsersByAllProducts(@Param("since") Instant since);

    /** Columns: version, userId, username, displayName, email, avatarUrl, lastSeenAt. */
    @Query("""
        select s.clientVersion, s.userId, u.username, u.displayName, u.email, u.avatarUrl, s.lastSeenAt
        from ProductLiveSession s join User u on u.userId = s.userId
        where s.productId = :productId and s.lastSeenAt >= :since
        order by s.lastSeenAt desc
        """)
    List<Object[]> findLiveViewersByProduct(@Param("productId") Long productId,
                                            @Param("since") Instant since);
}
