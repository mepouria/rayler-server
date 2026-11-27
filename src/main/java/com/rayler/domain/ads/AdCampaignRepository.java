package com.rayler.domain.ads;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AdCampaignRepository extends JpaRepository<AdCampaign, Long> {

    Optional<AdCampaign> findByExternalId(String externalId);

    List<AdCampaign> findAllByPlacementAndActiveTrue(String placement);

    long countByPlacementAndActiveTrue(String placement);

    Page<AdCampaign> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);
}
