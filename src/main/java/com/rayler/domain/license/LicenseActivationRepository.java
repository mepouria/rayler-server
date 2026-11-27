package com.rayler.domain.license;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface LicenseActivationRepository extends JpaRepository<LicenseActivation, Long> {
    Optional<LicenseActivation> findFirstByLicenseIdAndDeviceIdAndStatusOrderByActivatedAtDesc(
            Long licenseId, Long deviceId, String status);

    Optional<LicenseActivation> findFirstByLicenseIdAndDeviceIdOrderByActivatedAtDesc(
            Long licenseId, Long deviceId);

    Optional<LicenseActivation> findFirstByLicenseIdAndMemberUserIdAndStatusOrderByActivatedAtDesc(
            Long licenseId, Long memberUserId, String status);

    Optional<LicenseActivation> findByIdAndLicenseId(Long id, Long licenseId);

    Optional<LicenseActivation> findByExternalIdAndLicenseId(String externalId, Long licenseId);

    List<LicenseActivation> findByLicenseIdAndStatusOrderByLastSeenAtDesc(Long licenseId, String status);
    List<LicenseActivation> findByLicenseId(Long licenseId);
    long countByStatus(String status);

    List<LicenseActivation> findByLicenseIdAndMemberUserIdAndStatusOrderByLastSeenAtDesc(
            Long licenseId, Long memberUserId, String status);

    Optional<LicenseActivation> findByLicenseIdAndDeviceIdAndMemberUserIdAndStatus(
            Long licenseId, Long deviceId, Long memberUserId, String status);

    List<LicenseActivation> findByMemberUserId(Long memberUserId);

    /**
     * Concurrent usage per release version: counts distinct accounts holding an
     * active session whose launcher reports the given client version, joined to
     * the product through its license. Used by the admin releases panel.
     */
    @Query("""
        select a.clientVersion, count(distinct a.memberUserId)
        from LicenseActivation a join License l on a.licenseId = l.id
        where l.productId = :productId and a.status = 'active' and a.lastSeenAt >= :since
        group by a.clientVersion
        """)
    List<Object[]> countActiveUsageByProduct(@Param("productId") Long productId, @Param("since") Instant since);
}
