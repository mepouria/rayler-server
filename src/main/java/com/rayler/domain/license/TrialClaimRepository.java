package com.rayler.domain.license;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TrialClaimRepository extends JpaRepository<TrialClaim, Long> {
    java.util.List<TrialClaim> findByProductId(Long productId);
    Optional<TrialClaim> findByProductIdAndDeviceIdAndPolicyVersion(
            Long productId, Long deviceId, int policyVersion);
}
