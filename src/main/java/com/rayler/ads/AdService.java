package com.rayler.ads;

import com.rayler.domain.ads.AdCampaign;
import com.rayler.domain.ads.AdCampaignRepository;
import com.rayler.domain.ads.AdClick;
import com.rayler.domain.ads.AdClickRepository;
import com.rayler.domain.ads.AdImpression;
import com.rayler.domain.ads.AdImpressionRepository;
import com.rayler.domain.news.NewsPost;
import com.rayler.domain.news.NewsPostRepository;
import ir.mira.cache.Cache;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

/**
 * Advertising engine.
 *
 * Placements: topbar / footer / inline (content boxes) / video (pre-roll).
 * Schedules are evaluated server-side in Tehran time (date range + weekdays +
 * hour window). Views count only when the client confirms real visibility and
 * are deduplicated per viewer (1h window) - including guests, who get a
 * long-lived viewer cookie. Impressions carry an attribution context so Intel
 * publishers can be paid per post.
 */
@Service
public class AdService {

    public static final ZoneId TEHRAN = ZoneId.of("Asia/Tehran");
    private static final Set<String> PLACEMENTS = Set.of("topbar", "footer", "inline", "video", "home_inline", "products_inline", "intel_inline", "community_inline", "profile_inline", "learning_inline");

    private final AdCampaignRepository campaigns;
    private final AdImpressionRepository impressions;
    private final AdClickRepository clicks;
    private final NewsPostRepository posts;
    private final Cache cache;
    private final com.rayler.settings.SettingsService settings;

    public AdService(AdCampaignRepository campaigns, AdImpressionRepository impressions,
                     AdClickRepository clicks, NewsPostRepository posts, Cache cache,
                     com.rayler.settings.SettingsService settings) {
        this.campaigns = campaigns; this.impressions = impressions; this.clicks = clicks;
        this.posts = posts; this.cache = cache; this.settings = settings;
    }

    // ------------------------------------------------------------------
    // Public surface
    // ------------------------------------------------------------------

    /**
     * Active creatives for a placement (schedule-filtered). For inline boxes the
     * page filter narrows the candidates; the client rotates between them.
     * Each placement can be switched off independently from the admin panel -
     * a disabled placement always resolves to an empty list so every surface
     * (topbar, footer, boxes, video pre-roll) hides itself cleanly.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> activeFor(String placement, String page) {
        if (!PLACEMENTS.contains(placement)) throw new IllegalArgumentException("ad_placement_invalid");
        Map<String, Object> result = new LinkedHashMap<>();
        if (Math.max(0, settings.getLong("ads.placement_" + placement, 1L)) != 1L) {
            result.put("items", List.of());
            result.put("disabled", true);
            return result;
        }
        List<Map<String, Object>> items = new ArrayList<>();
        ZonedDateTime now = ZonedDateTime.now(TEHRAN);
        for (AdCampaign campaign : campaigns.findAllByPlacementAndActiveTrue(placement)) {
            if (!inSchedule(campaign, now)) continue;
            if (("inline".equals(placement) || "video".equals(placement))
                    && !pageMatches(campaign.getPages(), page)) continue;
            items.add(publicView(campaign));
        }
        items.sort((a, b) -> Integer.compare((int) b.get("priority"), (int) a.get("priority")));
        result.put("items", items);
        return result;
    }

    /** Record a view. Deduplicated per viewer per hour; guests included. */
    @Transactional
    public Map<String, Object> recordView(Long adId, String viewerKey, String contextType, String contextId) {
        AdCampaign campaign = campaigns.findById(adId).orElseThrow(() -> new IllegalArgumentException("ad_not_found"));
        String viewer = safeViewer(viewerKey);
        String context = clean(contextType, 32, "page");
        String ref = clean(contextId, 64, null);
        boolean counted = false;
        String dedupeKey = "ad-view:" + adId + ":" + viewer + ":" + hourBucket();
        try {
            counted = cache.putIfAbsent(dedupeKey, "1", Duration.ofHours(2));
        } catch (RuntimeException ignored) {
            counted = true; // cache unavailable: better to count than to lose stats
        }
        if (counted) {
            impressions.save(AdImpression.builder()
                    .adId(adId).viewerKey(viewer).contextType(context).contextId(ref)
                    .createdAt(Instant.now())
                    .build());
            campaign.setViewsCount(campaign.getViewsCount() + 1);
            campaigns.save(campaign);
        }
        return Map.of("ok", true, "counted", counted);
    }

    /** Record a click (30s debounce per viewer). */
    @Transactional
    public Map<String, Object> recordClick(Long adId, String viewerKey, String contextType, String contextId) {
        AdCampaign campaign = campaigns.findById(adId).orElseThrow(() -> new IllegalArgumentException("ad_not_found"));
        String viewer = safeViewer(viewerKey);
        String context = clean(contextType, 32, "page");
        String ref = clean(contextId, 64, null);
        boolean counted = false;
        String dedupeKey = "ad-click:" + adId + ":" + viewer + ":" + (System.currentTimeMillis() / 30_000);
        try {
            counted = cache.putIfAbsent(dedupeKey, "1", Duration.ofSeconds(60));
        } catch (RuntimeException ignored) {
            counted = true;
        }
        if (counted) {
            clicks.save(AdClick.builder()
                    .adId(adId).viewerKey(viewer).contextType(context).contextId(ref)
                    .createdAt(Instant.now())
                    .build());
            campaign.setClicksCount(campaign.getClicksCount() + 1);
            campaigns.save(campaign);
        }
        return Map.of("ok", true, "counted", counted);
    }

    // ------------------------------------------------------------------
    // Admin surface
    // ------------------------------------------------------------------

    /** Independent on/off switches for every placement (admin panel). */
    public Map<String, Object> adminPlacementConfig() {
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> placements = new LinkedHashMap<>();
        for (String placement : PLACEMENTS) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("enabled", Math.max(0, settings.getLong("ads.placement_" + placement, 1L)) == 1L);
            row.put("live_count", campaigns.countByPlacementAndActiveTrue(placement));
            placements.put(placement, row);
        }
        result.put("placements", placements);
        return result;
    }

    public Map<String, Object> adminUpdatePlacementConfig(Map<String, Object> body, Long adminId) {
        for (String placement : PLACEMENTS) {
            Object raw = body.get(placement);
            if (raw == null) continue;
            boolean enabled = Boolean.parseBoolean(String.valueOf(raw));
            settings.setLong("ads.placement_" + placement, enabled ? 1L : 0L, adminId);
        }
        return adminPlacementConfig();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> adminList(int page, int size) {
        Page<AdCampaign> data = campaigns.findAllByOrderByCreatedAtDescIdDesc(
                PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50))));
        List<Map<String, Object>> items = data.getContent().stream().map(this::adminView).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", data.getTotalElements());
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> adminDetail(String externalId) {
        AdCampaign campaign = campaigns.findByExternalId(externalId)
                .orElseThrow(() -> new IllegalArgumentException("ad_not_found"));
        Map<String, Object> m = adminView(campaign);
        m.put("unique_viewers", impressions.countUniqueViewers(campaign.getId()));
        m.put("intel_breakdown", intelBreakdown(campaign.getId()));
        return m;
    }

    /** Per-Intel-post attribution (views/clicks of ads rendered inside that post). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> intelBreakdown(Long adId) {
        Map<String, Long> views = new LinkedHashMap<>();
        for (Object[] row : impressions.countByContext(adId, "intel_post")) {
            views.put(String.valueOf(row[0]), ((Number) row[1]).longValue());
        }
        Map<String, Long> uniqueViewers = new LinkedHashMap<>();
        for (Object[] row : impressions.countUniqueViewersByContext(adId, "intel_post")) {
            uniqueViewers.put(String.valueOf(row[0]), ((Number) row[1]).longValue());
        }
        Map<String, Long> clicksByContext = new LinkedHashMap<>();
        for (Object[] row : clicks.countByContext(adId, "intel_post")) {
            clicksByContext.put(String.valueOf(row[0]), ((Number) row[1]).longValue());
        }
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(views.keySet());
        keys.addAll(clicksByContext.keySet());
        List<Map<String, Object>> items = new ArrayList<>();
        for (String key : keys) {
            long viewCount = views.getOrDefault(key, 0L);
            long clickCount = clicksByContext.getOrDefault(key, 0L);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("context_id", key);
            // Resolve post titles where possible (keys are external ids or slugs).
            posts.findById(parseLong(key)).ifPresent(post -> {
                row.put("title", post.getTitle());
                row.put("slug", post.getSlug());
                row.put("author_user_id", post.getAuthorUserId());
            });
            if (!row.containsKey("title")) {
                posts.findBySlug(key).ifPresent(post -> {
                    row.put("title", post.getTitle());
                    row.put("slug", post.getSlug());
                    row.put("author_user_id", post.getAuthorUserId());
                });
            }
            row.put("views", viewCount);
            row.put("unique_viewers", uniqueViewers.getOrDefault(key, 0L));
            row.put("clicks", clickCount);
            row.put("ctr", viewCount == 0 ? 0 : Math.round(clickCount * 10000.0 / viewCount) / 100.0);
            items.add(row);
        }
        items.sort((a, b) -> Long.compare((long) b.get("views"), (long) a.get("views")));
        return items;
    }

    @Transactional
    public Map<String, Object> adminCreate(Map<String, Object> body, Long adminId) {
        AdCampaign campaign = AdCampaign.builder().build();
        applyBody(campaign, body);
        campaign.setCreatedByAdminId(adminId);
        campaign.setViewsCount(0);
        campaign.setClicksCount(0);
        campaign.setUniqueViewers(0);
        return adminView(campaigns.save(campaign));
    }

    @Transactional
    public Map<String, Object> adminUpdate(String externalId, Map<String, Object> body) {
        AdCampaign campaign = campaigns.findByExternalId(externalId)
                .orElseThrow(() -> new IllegalArgumentException("ad_not_found"));
        applyBody(campaign, body);
        return adminView(campaigns.save(campaign));
    }

    @Transactional
    public Map<String, Object> adminToggle(String externalId, boolean active) {
        AdCampaign campaign = campaigns.findByExternalId(externalId)
                .orElseThrow(() -> new IllegalArgumentException("ad_not_found"));
        campaign.setActive(active);
        return adminView(campaigns.save(campaign));
    }

    @Transactional
    public Map<String, Object> adminDelete(String externalId) {
        AdCampaign campaign = campaigns.findByExternalId(externalId)
                .orElseThrow(() -> new IllegalArgumentException("ad_not_found"));
        campaigns.delete(campaign);
        return Map.of("ok", true);
    }

    private void applyBody(AdCampaign campaign, Map<String, Object> body) {
        if (body.containsKey("name")) campaign.setName(required(body.get("name"), 140));
        if (body.containsKey("placement")) {
            String placement = String.valueOf(body.get("placement")).trim().toLowerCase();
            if (!PLACEMENTS.contains(placement)) throw new IllegalArgumentException("ad_placement_invalid");
            campaign.setPlacement(placement);
        }
        if (body.containsKey("design_variant")) campaign.setDesignVariant(clamp(intValue(body.get("design_variant"), 1), 1, 4));
        if (body.containsKey("text")) campaign.setText(optional(body.get("text"), 120));
        if (body.containsKey("image_url")) campaign.setImageUrl(optional(body.get("image_url"), 512));
        if (body.containsKey("video_url")) campaign.setVideoUrl(optional(body.get("video_url"), 512));
        if (body.containsKey("target_url")) campaign.setTargetUrl(required(body.get("target_url"), 512));
        if (body.containsKey("pages")) campaign.setPages(optional(body.get("pages"), 120));
        if (body.containsKey("starts_at")) campaign.setStartsAt(instant(body.get("starts_at")));
        if (body.containsKey("ends_at")) campaign.setEndsAt(instant(body.get("ends_at")));
        if (body.containsKey("days_of_week")) campaign.setDaysOfWeek(optional(body.get("days_of_week"), 16));
        if (body.containsKey("hour_start")) campaign.setHourStart(intOrNull(body.get("hour_start")));
        if (body.containsKey("hour_end")) campaign.setHourEnd(intOrNull(body.get("hour_end")));
        if (body.containsKey("image_duration_seconds")) campaign.setImageDurationSeconds(clamp(intValue(body.get("image_duration_seconds"), 6), 3, 30));
        if (body.containsKey("skip_after_seconds")) campaign.setSkipAfterSeconds(clamp(intValue(body.get("skip_after_seconds"), 5), 0, 30));
        if (body.containsKey("priority")) campaign.setPriority(clamp(intValue(body.get("priority"), 0), 0, 100));
        if (body.containsKey("active")) campaign.setActive(Boolean.parseBoolean(String.valueOf(body.get("active"))));

        String placement = campaign.getPlacement() == null ? "" : campaign.getPlacement();
        if ("video".equals(placement)) {
            boolean hasImage = campaign.getImageUrl() != null && !campaign.getImageUrl().isBlank();
            boolean hasVideo = campaign.getVideoUrl() != null && !campaign.getVideoUrl().isBlank();
            if (!hasImage && !hasVideo) throw new IllegalArgumentException("ad_creative_required");
        } else if ("topbar".equals(placement) || "footer".equals(placement)) {
            if (campaign.getText() == null || campaign.getText().isBlank()) {
                throw new IllegalArgumentException("ad_text_required");
            }
            if (campaign.getText() != null && campaign.getText().length() > 60) {
                throw new IllegalArgumentException("ad_text_too_long");
            }
        } else if (placement.endsWith("_inline") || "inline".equals(placement)) {
            if (campaign.getImageUrl() == null || campaign.getImageUrl().isBlank()) {
                throw new IllegalArgumentException("ad_image_required");
            }
        }
        if (campaign.getStartsAt() != null && campaign.getEndsAt() != null
                && !campaign.getEndsAt().isAfter(campaign.getStartsAt())) {
            throw new IllegalArgumentException("ad_schedule_invalid");
        }
        Integer hourStart = campaign.getHourStart();
        Integer hourEnd = campaign.getHourEnd();
        if (hourStart != null && hourEnd != null && hourStart < 0 || hourStart != null && hourStart > 23
                || hourEnd != null && (hourEnd < 0 || hourEnd > 23)) {
            throw new IllegalArgumentException("ad_hours_invalid");
        }
    }

    // ------------------------------------------------------------------
    // Schedule evaluation
    // ------------------------------------------------------------------

    private boolean inSchedule(AdCampaign campaign, ZonedDateTime now) {
        Instant nowInstant = now.toInstant();
        if (campaign.getStartsAt() != null && nowInstant.isBefore(campaign.getStartsAt())) return false;
        if (campaign.getEndsAt() != null && !nowInstant.isBefore(campaign.getEndsAt())) return false;
        String days = campaign.getDaysOfWeek();
        if (days != null && !days.isBlank()) {
            int isoDay = now.getDayOfWeek().getValue(); // 1=Mon..7=Sun
            boolean matched = Arrays.stream(days.split(","))
                    .map(String::trim).filter(s -> !s.isEmpty())
                    .anyMatch(s -> {
                        try { return Integer.parseInt(s) == isoDay; } catch (NumberFormatException e) { return false; }
                    });
            if (!matched) return false;
        }
        Integer hourStart = campaign.getHourStart();
        Integer hourEnd = campaign.getHourEnd();
        if (hourStart != null && now.getHour() < hourStart) return false;
        if (hourEnd != null && now.getHour() >= hourEnd) return false;
        return true;
    }

    private boolean pageMatches(String pagesCsv, String page) {
        if (pagesCsv == null || pagesCsv.isBlank()) return true;
        if (page == null || page.isBlank()) return false;
        String target = page.trim().toLowerCase();
        return Arrays.stream(pagesCsv.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .anyMatch(s -> s.equalsIgnoreCase(target));
    }

    // ------------------------------------------------------------------
    // Views
    // ------------------------------------------------------------------

    private Map<String, Object> publicView(AdCampaign campaign) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", campaign.getId());
        m.put("external_id", campaign.getExternalId());
        m.put("placement", campaign.getPlacement());
        m.put("design_variant", campaign.getDesignVariant());
        m.put("text", campaign.getText());
        m.put("image_url", campaign.getImageUrl());
        m.put("video_url", campaign.getVideoUrl());
        m.put("target_url", campaign.getTargetUrl());
        m.put("image_duration_seconds", campaign.getImageDurationSeconds());
        m.put("skip_after_seconds", campaign.getSkipAfterSeconds());
        m.put("priority", campaign.getPriority());
        return m;
    }

    private Map<String, Object> adminView(AdCampaign campaign) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", campaign.getExternalId());
        m.put("database_id", campaign.getId());
        m.put("name", campaign.getName());
        m.put("placement", campaign.getPlacement());
        m.put("design_variant", campaign.getDesignVariant());
        m.put("text", campaign.getText());
        m.put("image_url", campaign.getImageUrl());
        m.put("video_url", campaign.getVideoUrl());
        m.put("target_url", campaign.getTargetUrl());
        m.put("pages", campaign.getPages());
        m.put("starts_at", campaign.getStartsAt() == null ? null : campaign.getStartsAt().toString());
        m.put("ends_at", campaign.getEndsAt() == null ? null : campaign.getEndsAt().toString());
        m.put("days_of_week", campaign.getDaysOfWeek());
        m.put("hour_start", campaign.getHourStart());
        m.put("hour_end", campaign.getHourEnd());
        m.put("image_duration_seconds", campaign.getImageDurationSeconds());
        m.put("skip_after_seconds", campaign.getSkipAfterSeconds());
        m.put("priority", campaign.getPriority());
        m.put("active", campaign.isActive());
        m.put("views", campaign.getViewsCount());
        m.put("clicks", campaign.getClicksCount());
        m.put("ctr", campaign.getViewsCount() == 0 ? 0
                : Math.round(campaign.getClicksCount() * 10000.0 / campaign.getViewsCount()) / 100.0);
        m.put("created_at", campaign.getCreatedAt() == null ? null : campaign.getCreatedAt().toString());
        return m;
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static String hourBucket() {
        return java.time.LocalDate.now(TEHRAN) + "T" + java.time.LocalTime.now(TEHRAN).truncatedTo(java.time.temporal.ChronoUnit.HOURS);
    }

    private static String safeViewer(String viewerKey) {
        if (viewerKey == null || viewerKey.isBlank()) return "anonymous";
        String clean = viewerKey.trim();
        return clean.length() <= 64 ? clean : clean.substring(0, 64);
    }

    private static String clean(String value, int maxLength, String fallback) {
        if (value == null || value.isBlank()) return fallback;
        String result = value.trim();
        return result.length() <= maxLength ? result : result.substring(0, maxLength);
    }

    private static Long parseLong(String value) {
        try { return Long.parseLong(value); } catch (Exception e) { return -1L; }
    }

    private static String required(Object value, int maxLength) {
        if (value == null) throw new IllegalArgumentException("ad_field_required");
        String result = String.valueOf(value).trim();
        if (result.isEmpty()) throw new IllegalArgumentException("ad_field_required");
        return result.length() <= maxLength ? result : result.substring(0, maxLength);
    }

    private static String optional(Object value, int maxLength) {
        if (value == null) return null;
        String result = String.valueOf(value).trim();
        if (result.isEmpty()) return null;
        return result.length() <= maxLength ? result : result.substring(0, maxLength);
    }

    private static Instant instant(Object value) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        try { return Instant.parse(String.valueOf(value).trim()); } catch (Exception e) { return null; }
    }

    private static Integer intOrNull(Object value) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        return intValue(value, null);
    }

    private static Integer intValue(Object value, Integer fallback) {
        if (value == null) return fallback;
        try { return Integer.parseInt(String.valueOf(value).trim()); } catch (NumberFormatException e) { return fallback; }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
