package com.rayler.domain.license;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface DeviceFingerprintRepository extends JpaRepository<DeviceFingerprint, Long> {
    Optional<DeviceFingerprint> findByFingerprintHash(String fingerprintHash);
    Optional<DeviceFingerprint> findByExternalId(String externalId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from DeviceFingerprint d where d.fingerprintHash = :hash")
    Optional<DeviceFingerprint> findByFingerprintHashForUpdate(@Param("hash") String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from DeviceFingerprint d where d.id = :id")
    Optional<DeviceFingerprint> findByIdForUpdate(@Param("id") Long id);
}
