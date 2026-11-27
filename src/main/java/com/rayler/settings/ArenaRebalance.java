package com.rayler.settings;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One-shot 2026-11 progression rebalance.
 *
 * The original Arena defaults made levels practically unreachable (comments
 * were worth 8 XP while level gates sat at 1500+), so the owner asked for a
 * much softer curve. This runner overwrites the affected numeric settings ONCE
 * (version-gated by the "arena.rebalance_version" row). After it has run, the
 * owner can still tune every value from the admin panel as usual.
 */
@Component
public class ArenaRebalance implements ApplicationRunner {

    public static final String VERSION_KEY = "arena.rebalance_version";
    public static final String TARGET_VERSION = "2";

    private final SiteSettingRepository settings;

    public ArenaRebalance(SiteSettingRepository settings) {
        this.settings = settings;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        SiteSetting version = settings.findBySettingKey(VERSION_KEY).orElse(null);
        if (version != null && TARGET_VERSION.equals(version.getSettingValue())) return;

        Map<String, String> values = new LinkedHashMap<>();
        // XP events: much more generous.
        values.put("xp.purchase", "150");
        values.put("xp.thread", "40");
        values.put("xp.reply", "15");
        values.put("xp.comment", "15");
        values.put("xp.review", "20");
        values.put("xp.comment_like", "6");
        values.put("xp.referral", "200");
        // Level curve: 45 * (level-1)^1.18 instead of 120 * (level-1)^1.25.
        values.put("arena.level_base", "45");
        values.put("arena.level_exponent", "118");
        // Cosmetic gates (constants live in ArenaService - these mirror them).
        values.put("banner.custom_level", "250");
        // Rank ladder: reachable for genuinely active members.
        values.put("arena.rank.2", "300");
        values.put("arena.rank.3", "800");
        values.put("arena.rank.4", "1800");
        values.put("arena.rank.5", "3600");
        values.put("arena.rank.6", "7000");
        values.put("arena.rank.7", "14000");
        // Community trust tiers follow the softer XP scale.
        values.put("community.tier1_level", "2");
        values.put("community.tier3_xp", "400");
        values.put("community.tier4_xp", "1200");
        values.put("community.cooldown_tier1_hours", "24");
        values.put("community.cooldown_tier2_hours", "12");
        values.put("community.cooldown_tier3_hours", "6");
        values.put("community.cooldown_tier4_hours", "2");
        // Easter-egg hunt defaults.
        values.put("arena.easter_egg_max_claims", "0");
        values.put("arena.easter_egg_reward_xp", "400");
        values.put("arena.easter_egg_reward_rp", "150");

        for (Map.Entry<String, String> entry : values.entrySet()) {
            SiteSetting row = settings.findBySettingKey(entry.getKey()).orElseGet(() ->
                    SiteSetting.builder().settingKey(entry.getKey()).build());
            row.setSettingValue(entry.getValue());
            settings.save(row);
        }
        SiteSetting marker = settings.findBySettingKey(VERSION_KEY).orElseGet(() ->
                SiteSetting.builder().settingKey(VERSION_KEY).build());
        marker.setSettingValue(TARGET_VERSION);
        settings.save(marker);
    }
}
