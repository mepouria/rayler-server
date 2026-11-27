package com.rayler.domain.wallet;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface WalletTopupRepository extends JpaRepository<WalletTopup, Long> {

    Optional<WalletTopup> findByProviderAuthority(String authority);

    Optional<WalletTopup> findByExternalId(String externalId);
}
