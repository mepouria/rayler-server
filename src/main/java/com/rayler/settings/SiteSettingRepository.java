package com.rayler.settings;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SiteSettingRepository extends JpaRepository<SiteSetting, Long> {
    java.util.Optional<SiteSetting> findBySettingKey(String settingKey);
}
