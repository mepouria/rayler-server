package com.rayler.domain.community;
import org.springframework.data.jpa.repository.JpaRepository; import java.util.List;
public interface CommunityCategoryRepository extends JpaRepository<CommunityCategory,Long>{ List<CommunityCategory> findByActiveTrueOrderBySortOrderAscNameEnAsc(); }
