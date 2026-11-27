package com.rayler.settings;

import com.rayler.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/** Site-wide runtime settings (admin-controlled), persisted in the database. */
@Service
public class SettingsService {

    public static final String REVIEWS_REQUIRE_APPROVAL = "reviews.require_approval";
    public static final String COMMUNITY_REQUIRE_THREAD_APPROVAL = "community.require_thread_approval";
    public static final String SUPPORT_LIVE_CHAT_ENABLED = "support.live_chat_enabled";
    public static final String REVIEWS_REQUIRE_PURCHASE = "reviews.require_purchase";
    public static final String NEWS_COMMENTS_REQUIRE_APPROVAL = "news.comments_require_approval";
    public static final String NEWS_COMMENTS_ENABLED_BY_DEFAULT = "news.comments_enabled_by_default";
    public static final String MAINTENANCE_MODE = "platform.maintenance_mode";

    /** Numeric (tunable) settings: arena engine, community tiers, banner gates. */
    public static final Map<String, Long> NUMERIC_DEFAULTS = Map.ofEntries(
            java.util.Map.entry("community.tier1_level", 2L),
            java.util.Map.entry("community.tier2_purchases", 1L),
            java.util.Map.entry("community.tier3_xp", 400L),
            java.util.Map.entry("community.tier3_purchases", 2L),
            java.util.Map.entry("community.tier4_xp", 1200L),
            java.util.Map.entry("community.tier4_purchases", 3L),
            java.util.Map.entry("community.cooldown_tier1_hours", 24L),
            java.util.Map.entry("community.cooldown_tier2_hours", 12L),
            java.util.Map.entry("community.cooldown_tier3_hours", 6L),
            java.util.Map.entry("community.cooldown_tier4_hours", 2L),
            java.util.Map.entry("community.star_tier", 3L),
            java.util.Map.entry("banner.custom_level", 250L),
            java.util.Map.entry("xp.purchase", 150L),
            java.util.Map.entry("xp.thread", 40L),
            java.util.Map.entry("xp.reply", 15L),
            java.util.Map.entry("xp.comment", 15L),
            java.util.Map.entry("xp.review", 20L),
            java.util.Map.entry("xp.comment_like", 6L),
            java.util.Map.entry("xp.referral", 200L),
            java.util.Map.entry("rp.purchase", 200L),
            java.util.Map.entry("rp.referral", 300L),
            java.util.Map.entry("rp.usage_step", 100L),
            java.util.Map.entry("arena.level_base", 45L),
            java.util.Map.entry("arena.level_exponent", 118L),
            java.util.Map.entry("arena.rank.2", 300L),
            java.util.Map.entry("arena.rank.3", 800L),
            java.util.Map.entry("arena.rank.4", 1800L),
            java.util.Map.entry("arena.rank.5", 3600L),
            java.util.Map.entry("arena.rank.6", 7000L),
            java.util.Map.entry("arena.rank.7", 14000L),
            java.util.Map.entry("arena.level_code_percent", 15L),
            java.util.Map.entry("arena.level_code_valid_days", 30L),
            java.util.Map.entry("arena.usage_step_hours", 50L),
            java.util.Map.entry("arena.easter_egg_max_claims", 0L),
            java.util.Map.entry("arena.easter_egg_reward_xp", 400L),
            java.util.Map.entry("arena.easter_egg_reward_rp", 150L),
            java.util.Map.entry("arena.badsport.admin_exempt", 1L),
            java.util.Map.entry("admin.can_grant_verifications", 0L),
            java.util.Map.entry("ads.placement_topbar", 1L),
            java.util.Map.entry("ads.placement_footer", 1L),
            java.util.Map.entry("ads.placement_inline", 1L),
            java.util.Map.entry("ads.placement_video", 1L),
            java.util.Map.entry("referral.min_order_amount", 0L)
    );

    /** Free-text settings (invites share text, easter-egg code, ...). */
    public static final Map<String, String> TEXT_DEFAULTS = Map.of(
            "arena.easter_egg_code", "blackice",
            "arena.easter_egg_hint", "",
            "arena.badsport.admin_included", "",
            "referral.share_message", "با کد دعوت من در Rayler ثبت‌نام کن و وارد نبرد شو! ##code"
    );
    private static final Map<String, String> DEFAULTS = Map.of(
            REVIEWS_REQUIRE_APPROVAL, "true",
            REVIEWS_REQUIRE_PURCHASE, "true",
            COMMUNITY_REQUIRE_THREAD_APPROVAL, "true",
            SUPPORT_LIVE_CHAT_ENABLED, "true",
            NEWS_COMMENTS_REQUIRE_APPROVAL, "true",
            NEWS_COMMENTS_ENABLED_BY_DEFAULT, "true"
    );

    private final SiteSettingRepository settings;

    public SettingsService(SiteSettingRepository settings) {
        this.settings = settings;
    }

    @Transactional
    public boolean isOn(String key) {
        SiteSetting row = settings.findBySettingKey(key).orElse(null);
        String value = row == null ? DEFAULTS.getOrDefault(key, "true") : row.getSettingValue();
        return Boolean.parseBoolean(value);
    }

    @Transactional
    public Map<String, Object> all() {
        Map<String, Object> result = new LinkedHashMap<>();
        DEFAULTS.keySet().stream().sorted().forEach(key -> {
            SiteSetting row = settings.findBySettingKey(key).orElse(null);
            result.put(key.replace('.', '_'), row == null
                    ? Boolean.parseBoolean(DEFAULTS.get(key))
                    : Boolean.parseBoolean(row.getSettingValue()));
        });
        result.put("maintenance_mode", maintenanceMode());
        return result;
    }

    @Transactional
    public Map<String, Object> update(Map<String, Object> body, Long adminId) {
        for (String key : DEFAULTS.keySet()) {
            Object raw = body.get(key) != null ? body.get(key) : body.get(key.replace('.', '_'));
            if (raw == null) continue;
            String value = String.valueOf(raw).equalsIgnoreCase("true") ? "true" : "false";
            SiteSetting row = settings.findBySettingKey(key).orElseGet(() ->
                    SiteSetting.builder().settingKey(key).build());
            row.setSettingValue(value);
            row.setUpdatedByAdminId(adminId);
            settings.save(row);
        }
        Object maintenance = body.get("maintenance_mode");
        if (maintenance != null) {
            String mode = String.valueOf(maintenance).trim().toLowerCase();
            if (!java.util.Set.of("off", "website", "platform").contains(mode))
                throw new IllegalArgumentException("maintenance_mode_invalid");
            SiteSetting row = settings.findBySettingKey(MAINTENANCE_MODE).orElseGet(() ->
                    SiteSetting.builder().settingKey(MAINTENANCE_MODE).build());
            row.setSettingValue(mode);
            row.setUpdatedByAdminId(adminId);
            settings.save(row);
        }
        return all();
    }

    /** Boolean map used by public surfaces (e.g. composer hints). */
    @Transactional(readOnly = true)
    public Map<String, Boolean> publicFlags() {
        Map<String, Boolean> flags = new LinkedHashMap<>();
        flags.put("reviews_require_approval", isOn(REVIEWS_REQUIRE_APPROVAL));
        flags.put("community_require_thread_approval", isOn(COMMUNITY_REQUIRE_THREAD_APPROVAL));
        flags.put("live_chat_enabled", isOn(SUPPORT_LIVE_CHAT_ENABLED));
        flags.put("news_comments_enabled_by_default", isOn(NEWS_COMMENTS_ENABLED_BY_DEFAULT));
        flags.put("news_comments_require_approval", isOn(NEWS_COMMENTS_REQUIRE_APPROVAL));
        return flags;
    }

    @Transactional(readOnly = true)
    public String maintenanceMode() {
        SiteSetting row = settings.findBySettingKey(MAINTENANCE_MODE).orElse(null);
        String mode = row == null ? "off" : row.getSettingValue();
        return java.util.Set.of("off", "website", "platform").contains(mode) ? mode : "off";
    }

    // ------------------------------------------------------------------
    // Numeric (tunable) settings
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public long getLong(String key, Long fallback) {
        SiteSetting row = settings.findBySettingKey(key).orElse(null);
        if (row == null) return fallback == null ? 0L : fallback;
        try { return Long.parseLong(row.getSettingValue().trim()); }
        catch (Exception ignored) { return fallback == null ? 0L : fallback; }
    }

    @Transactional
    public void setLong(String key, long value, Long adminId) {
        if (!NUMERIC_DEFAULTS.containsKey(key)) throw new IllegalArgumentException("unknown_setting_key");
        SiteSetting row = settings.findBySettingKey(key).orElseGet(() -> SiteSetting.builder().settingKey(key).build());
        row.setSettingValue(String.valueOf(value));
        row.setUpdatedByAdminId(adminId);
        settings.save(row);
    }

    /** All numeric settings with their current values (admin gamification console). */
    @Transactional(readOnly = true)
    public Map<String, Long> allNumeric() {
        Map<String, Long> result = new LinkedHashMap<>();
        NUMERIC_DEFAULTS.keySet().stream().sorted().forEach(key -> result.put(key, getLong(key, NUMERIC_DEFAULTS.get(key))));
        return result;
    }

    // ------------------------------------------------------------------
    // Free-text settings
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public String getText(String key) {
        String fallback = TEXT_DEFAULTS.getOrDefault(key, "");
        SiteSetting row = settings.findBySettingKey(key).orElse(null);
        if (row == null || row.getSettingValue() == null || row.getSettingValue().isBlank()) return fallback;
        return row.getSettingValue();
    }

    @Transactional
    public void setText(String key, String value, Long adminId) {
        if (!TEXT_DEFAULTS.containsKey(key)) throw new IllegalArgumentException("unknown_setting_key");
        String clean = value == null ? "" : value.trim();
        if (clean.length() > 250) clean = clean.substring(0, 250);
        SiteSetting row = settings.findBySettingKey(key).orElseGet(() -> SiteSetting.builder().settingKey(key).build());
        row.setSettingValue(clean);
        row.setUpdatedByAdminId(adminId);
        settings.save(row);
    }

    @Transactional(readOnly = true)
    public Map<String, String> allText() {
        Map<String, String> result = new LinkedHashMap<>();
        TEXT_DEFAULTS.keySet().stream().sorted().forEach(key -> result.put(key, getText(key)));
        return result;
    }
}
