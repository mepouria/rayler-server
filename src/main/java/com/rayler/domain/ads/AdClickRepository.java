package com.rayler.domain.ads;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface AdClickRepository extends JpaRepository<AdClick, Long> {

    @Query("select c.contextId, count(c) from AdClick c where c.adId = :adId and c.contextType = :contextType group by c.contextId")
    List<Object[]> countByContext(@Param("adId") Long adId, @Param("contextType") String contextType);
}
