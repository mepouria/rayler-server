package com.rayler.domain.community;
import org.springframework.data.jpa.repository.JpaRepository; import java.util.Optional;
public interface CommunityPermissionRepository extends JpaRepository<CommunityPermission,Long>{ Optional<CommunityPermission> findByUserId(Long userId); }
