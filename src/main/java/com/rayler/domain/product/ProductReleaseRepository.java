package com.rayler.domain.product;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ProductReleaseRepository extends JpaRepository<ProductRelease, Long> {

    Optional<ProductRelease> findByProductIdAndReleaseVersion(Long productId, String releaseVersion);
    Optional<ProductRelease> findByProductIdAndReleaseVersionAndChannel(Long productId, String releaseVersion, String channel);

    List<ProductRelease> findByProductIdOrderByCreatedAtDesc(Long productId);

    List<ProductRelease> findByProductIdAndStatusInAndChannelOrderByPublishedAtDesc(
            Long productId, List<String> statuses, String channel);

    Optional<ProductRelease> findFirstByProductIdAndStatusInOrderByPublishedAtDesc(
            Long productId, List<String> statuses);

    Optional<ProductRelease> findFirstByProductIdAndStatusAndChannelOrderByPublishedAtDesc(
            Long productId,
            String status,
            String channel
    );
}