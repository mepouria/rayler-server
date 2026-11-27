package com.rayler.domain.license;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface LicenseDeviceRepository extends JpaRepository<LicenseDevice, Long> {
    List<LicenseDevice> findByLicenseIdAndStatus(Long licenseId, String status);
    long countByLicenseIdAndStatus(Long licenseId, String status);
    Optional<LicenseDevice> findByLicenseIdAndHwid(Long licenseId, String hwid);
}
