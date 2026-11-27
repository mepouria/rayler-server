package com.rayler.domain.user;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ReferralConversionRepository extends JpaRepository<ReferralConversion, Long> {
    Optional<ReferralConversion> findByReferredUserId(Long referredUserId);
    boolean existsByReferredUserId(Long referredUserId);
    long countByReferrerUserId(Long referrerUserId);
    List<ReferralConversion> findTop20ByReferrerUserIdOrderByCreatedAtDesc(Long referrerUserId);
}
