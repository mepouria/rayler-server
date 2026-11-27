package com.rayler.domain.license;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LicenseMemberRepository extends JpaRepository<LicenseMember, Long> {
    List<LicenseMember> findByLicenseIdAndStatus(Long licenseId, String status);
    List<LicenseMember> findByLicenseId(Long licenseId);
    List<LicenseMember> findByLicenseIdAndStatusOrderByAcceptedAtAsc(Long licenseId, String status);
    Optional<LicenseMember> findByLicenseIdAndUserId(Long licenseId, Long userId);
    Optional<LicenseMember> findByExternalIdAndLicenseId(String externalId, Long licenseId);
    List<LicenseMember> findByUserIdAndStatus(Long userId, String status);
    List<LicenseMember> findByUserId(Long userId);
    long countByLicenseIdAndStatus(Long licenseId, String status);
    long countByStatus(String status);
    boolean existsByLicenseIdAndUserIdAndStatus(Long licenseId, Long userId, String status);
}
