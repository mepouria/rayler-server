package com.rayler.domain.ads;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface AdImpressionRepository extends JpaRepository<AdImpression, Long> {

    @Query("select i.contextId, count(i) from AdImpression i where i.adId = :adId and i.contextType = :contextType group by i.contextId")
    List<Object[]> countByContext(@Param("adId") Long adId, @Param("contextType") String contextType);

    @Query("select count(distinct i.viewerKey) from AdImpression i where i.adId = :adId")
    long countUniqueViewers(@Param("adId") Long adId);

    @Query("select i.contextId, count(distinct i.viewerKey) from AdImpression i where i.adId = :adId and i.contextType = :contextType group by i.contextId")
    List<Object[]> countUniqueViewersByContext(@Param("adId") Long adId, @Param("contextType") String contextType);
}
