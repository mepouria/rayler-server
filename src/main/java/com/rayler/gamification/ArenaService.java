package com.rayler.gamification;

import com.rayler.domain.gamification.*;
import com.rayler.domain.payment.DiscountCode;
import com.rayler.domain.payment.DiscountCodeRepository;
import com.rayler.domain.payment.OrderRepository;
import com.rayler.domain.user.ReferralConversionRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.license.LicenseService;
import com.rayler.notification.NotificationService;
import com.rayler.notification.NotificationStreamService;
import com.rayler.settings.SettingsService;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.*;
import java.util.*;

/**
 * The Arena - Rayler's progression engine (the word "gamification" never appears
 * in the product; users see "آرنا" / ranks / levels / badges).
 *
 * Two independent progression axes:
 *  - LEVEL (XP): earned from purchases, approved comments/reviews, likes received,
 *    posts and interactions. Curve grows super-linearly; level 5000 exists on
 *    paper but is practically unreachable.
 *  - RANK (RP): earned from milestone tasks, invites, purchases and real product
 *    usage hours. Seven ranks, the last two deliberately brutal.
 *
 * Plus: secret badges (max 2 showcased), milestone rewards (licenses/codes),
 * profile customization (banners, animated characters, animated frames),
 * bad-sport escalation with profanity detection, and tiny XP toasts over SSE.
 */
@Service
public class ArenaService {

    public static final ZoneId TEHRAN = ZoneId.of("Asia/Tehran");

    // ---- tunable setting keys ----
    public static final String LEVEL_BASE = "arena.level_base";
    public static final String LEVEL_EXPONENT = "arena.level_exponent";
    public static final String BANNER_CUSTOM_LEVEL = "banner.custom_level";
    public static final String LEVEL_CODE_PERCENT = "arena.level_code_percent";
    public static final String LEVEL_CODE_VALID_DAYS = "arena.level_code_valid_days";
    public static final String RP_PURCHASE = "rp.purchase";
    public static final String RP_REFERRAL = "rp.referral";
    public static final String RP_USAGE_STEP = "rp.usage_step";
    public static final String USAGE_STEP_HOURS = "arena.usage_step_hours";
    public static final String XP_PURCHASE = "xp.purchase";
    public static final String XP_THREAD = "xp.thread";
    public static final String XP_REPLY = "xp.reply";
    public static final String XP_COMMENT = "xp.comment";
    public static final String XP_REVIEW = "xp.review";
    public static final String XP_COMMENT_LIKE = "xp.comment_like";
    public static final String XP_REFERRAL = "xp.referral";

    // community trust tiers (posting policy) - kept from the legacy engine
    public static final String TIER1_LEVEL = "community.tier1_level";
    public static final String TIER2_PURCHASES = "community.tier2_purchases";
    public static final String TIER3_XP = "community.tier3_xp";
    public static final String TIER3_PURCHASES = "community.tier3_purchases";
    public static final String TIER4_XP = "community.tier4_xp";
    public static final String TIER4_PURCHASES = "community.tier4_purchases";
    public static final String COOLDOWN_TIER1_HOURS = "community.cooldown_tier1_hours";
    public static final String COOLDOWN_TIER2_HOURS = "community.cooldown_tier2_hours";
    public static final String COOLDOWN_TIER3_HOURS = "community.cooldown_tier3_hours";
    public static final String COOLDOWN_TIER4_HOURS = "community.cooldown_tier4_hours";
    public static final String STAR_TIER = "community.star_tier";

    /** Banner catalog: key -> required level. "aurora" is the free default.
     *  2026-11 rebalance: gates are intentionally soft now - every active
     *  member should touch the next cosmetic within weeks, not years. */
    public static final LinkedHashMap<String, Integer> BANNERS = new LinkedHashMap<>(Map.ofEntries(
            Map.entry("aurora", 0),
            Map.entry("ember", 5),
            Map.entry("ocean", 10),
            Map.entry("violet", 18),
            Map.entry("circuit", 30),
            Map.entry("nebula", 45),
            Map.entry("prism", 65),
            Map.entry("midnight", 90),
            Map.entry("phoenix", 120),
            Map.entry("royal", 160)
    ));

    /** Animated companion characters: key -> required level (rendered on the profile banner). */
    public static final LinkedHashMap<String, Integer> CHARACTERS = new LinkedHashMap<>(Map.ofEntries(
            Map.entry("drone", 60),
            Map.entry("wisp", 120),
            Map.entry("mech", 200),
            Map.entry("dragonling", 300)
    ));

    /** Animated avatar frames: key -> required level. */
    public static final LinkedHashMap<String, Integer> FRAMES = new LinkedHashMap<>(Map.ofEntries(
            Map.entry("lime-pulse", 80),
            Map.entry("cyber-ring", 150),
            Map.entry("star-crown", 250),
            Map.entry("legend-aura", 400)
    ));

    /** The seven ranks. RP thresholds are admin-tunable via arena.rank.N settings. */
    public static final List<Map<String, Object>> RANKS = buildRankCatalog();

    private static List<Map<String, Object>> buildRankCatalog() {
        // 2026-11: operator-style codenames (tactical/esports flavour, like the
        // rank names of Rainbow-six style shooters - not identical, not formal).
        String[][] data = {
                {"1", "scout", "اسکاوت", "Scout", "#9aa7b8"},
                {"2", "commando", "کماندو", "Commando", "#8ed6e7"},
                {"3", "ranger", "رینجر", "Ranger", "#7ed4b0"},
                {"4", "hunter", "هانتر", "Hunter", "#e7bd7a"},
                {"5", "phantom", "فانتوم", "Phantom", "#d7a84c"},
                {"6", "raven", "ریون", "Raven", "#af8bfa"},
                {"7", "legend", "لجند", "Legend", "#ed8bc9"}
        };
        long[] defaults = {0, 300, 800, 1800, 3600, 7000, 14000};
        List<Map<String, Object>> ranks = new ArrayList<>();
        for (int i = 0; i < data.length; i++) {
            Map<String, Object> rank = new LinkedHashMap<>();
            rank.put("index", Integer.parseInt(data[i][0]));
            rank.put("key", data[i][1]);
            rank.put("name_fa", data[i][2]);
            rank.put("name_en", data[i][3]);
            rank.put("color", data[i][4]);
            rank.put("default_rp", defaults[i]);
            ranks.add(rank);
        }
        return List.copyOf(ranks);
    }

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final UserRepository users;
    private final com.rayler.domain.gamification.BadSportIncidentRepository badSportIncidents;
    private final UserProgressRepository progressRepo;
    private final UserBadgeRepository userBadges;
    private final BadgeDefRepository badgeDefs;
    private final TaskDefRepository taskDefs;
    private final TaskProgressRepository taskProgress;
    private final XpEventLogRepository xpEvents;
    private final ArenaRewardRepository rewards;
    private final ArenaRewardClaimRepository rewardClaims;
    private final ProductUsageStatRepository usageStats;
    private final ReferralConversionRepository referrals;
    private final OrderRepository orders;
    private final DiscountCodeRepository discounts;
    private final LicenseService licenses;
    private final NotificationService notifications;
    private final NotificationStreamService streams;
    private final SettingsService settings;
    private final EntityManager em;

    public ArenaService(UserRepository users,
                        com.rayler.domain.gamification.BadSportIncidentRepository badSportIncidents,
                        UserProgressRepository progressRepo,
                        UserBadgeRepository userBadges,
                        BadgeDefRepository badgeDefs,
                        TaskDefRepository taskDefs,
                        TaskProgressRepository taskProgress,
                        XpEventLogRepository xpEvents,
                        ArenaRewardRepository rewards,
                        ArenaRewardClaimRepository rewardClaims,
                        ProductUsageStatRepository usageStats,
                        ReferralConversionRepository referrals,
                        OrderRepository orders,
                        DiscountCodeRepository discounts,
                        LicenseService licenses,
                        NotificationService notifications,
                        NotificationStreamService streams,
                        SettingsService settings,
                        EntityManager em) {
        this.users = users; this.badSportIncidents = badSportIncidents; this.progressRepo = progressRepo; this.userBadges = userBadges;
        this.badgeDefs = badgeDefs; this.taskDefs = taskDefs; this.taskProgress = taskProgress;
        this.xpEvents = xpEvents; this.rewards = rewards; this.rewardClaims = rewardClaims;
        this.usageStats = usageStats; this.referrals = referrals; this.orders = orders;
        this.discounts = discounts; this.licenses = licenses; this.notifications = notifications;
        this.streams = streams; this.settings = settings; this.em = em;
    }

    // ==================================================================
    // Level curve + rank math
    // ==================================================================

    /** Cumulative XP required to reach a level (level 1 = 0 XP). */
    public long xpForLevel(long level) {
        if (level <= 1) return 0;
        double base = Math.max(10, setting(LEVEL_BASE, 45L));
        double exponent = Math.max(1.0, setting(LEVEL_EXPONENT, 118L) / 100.0);
        return Math.round(base * Math.pow(level - 1, exponent));
    }

    /** The level a user with the given total XP sits at. */
    public int level(long xpTotal) {
        if (xpTotal <= 0) return 1;
        int lo = 1, hi = 20000;
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (xpForLevel(mid) <= xpTotal) lo = mid; else hi = mid - 1;
        }
        return lo;
    }

    public long rankThreshold(int rankIndex) {
        if (rankIndex <= 1) return 0;
        return setting("arena.rank." + rankIndex, ((Number) RANKS.get(rankIndex - 1).get("default_rp")).longValue());
    }

    /** Rank index (1..7) for the given rank points. */
    public int rankIndex(long rankPoints) {
        int index = 1;
        for (int i = 2; i <= 7; i++) if (rankPoints >= rankThreshold(i)) index = i;
        return index;
    }

    public Map<String, Object> rankInfo(int index) {
        return RANKS.get(Math.max(0, Math.min(6, index - 1)));
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> rankByKey(String key) {
        for (Map<String, Object> rank : RANKS) if (rank.get("key").equals(key)) return rank;
        return (Map<String, Object>) RANKS.get(0);
    }

    public static String rankName(int index) {
        Map<String, Object> rank = RANKS.get(Math.max(0, Math.min(6, index - 1)));
        return String.valueOf(rank.get("name_fa"));
    }

    // ==================================================================
    // Progress access (lazy row creation + one-time legacy migration)
    // ==================================================================

    @Transactional
    public UserProgress progress(Long userId) {
        UserProgress progress = progressRepo.findByUserId(userId).orElse(null);
        if (progress != null) return progress;
        User user = users.findById(userId).orElse(null);
        if (user == null) throw new IllegalArgumentException("user_not_found");
        // First touch: migrate lifetime XP/RP from historical activity so
        // existing members don't start from zero after the upgrade.
        Map<String, Long> stats = bulkStats(List.of(userId)).getOrDefault(userId, Map.of());
        long legacyXp = legacyXp(stats);
        long legacyRp = Math.max(0, stats.getOrDefault("purchases", 0L)) * Math.max(0, setting(RP_PURCHASE, 200L))
                + stats.getOrDefault("referrals", 0L) * Math.max(0, setting(RP_REFERRAL, 300L));
        progress = progressRepo.save(UserProgress.builder()
                .userId(userId)
                .xpTotal(legacyXp)
                .rankPoints(legacyRp)
                .levelReached(Math.max(1, level(legacyXp)))
                .rankReached(Math.max(1, rankIndex(legacyRp)))
                .likesReceived(stats.getOrDefault("likes_received", 0L))
                .totalSpentRials(stats.getOrDefault("spent_rials", 0L))
                .build());
        return progress;
    }

    // ==================================================================
    // Compatibility layer: author chips / posting tiers / banner catalog
    // ==================================================================

    @Transactional(readOnly = true)
    public Map<String, Object> profile(Long userId) {
        User user = users.findById(userId).orElse(null);
        if (user == null) return Map.of();
        return buildSummary(user, false);
    }

    @Transactional(readOnly = true)
    public Map<Long, Map<String, Object>> profiles(Collection<Long> userIds) {
        return profiles(userIds, false);
    }

    @Transactional(readOnly = true)
    public Map<Long, Map<String, Object>> profiles(Collection<Long> userIds, boolean includeHidden) {
        if (userIds == null || userIds.isEmpty()) return Map.of();
        List<Long> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Map.of();
        Map<Long, UserProgress> progressMap = new HashMap<>();
        for (UserProgress p : progressRepo.findAllByUserIds(ids)) progressMap.put(p.getUserId(), p);
        Map<Long, User> userMap = new HashMap<>();
        for (User u : users.findAllById(ids)) userMap.put(u.getUserId(), u);
        Map<Long, List<String>> equipped = equippedBadgeMap(ids);
        // One bulkStats round for everyone (also feeds the purchases count used by tiers).
        Map<Long, Map<String, Long>> stats = bulkStats(ids);
        Map<Long, Map<String, Object>> result = new LinkedHashMap<>();
        for (Long id : ids) {
            User u = userMap.get(id);
            if (u == null) continue;
            UserProgress p = progressMap.get(id);
            long xp = p == null ? legacyXp(stats.getOrDefault(id, Map.of())) : p.getXpTotal();
            long rp = p == null ? 0 : p.getRankPoints();
            long purchases = stats.getOrDefault(id, Map.of()).getOrDefault("purchases", 0L);
            result.put(id, summary(u, p, xp, rp, purchases, equipped.getOrDefault(id, List.of()), !includeHidden));
        }
        return result;
    }

    private Map<String, Object> buildSummary(User user, boolean respectPrivacy) {
        UserProgress p = progressRepo.findByUserId(user.getUserId()).orElse(null);
        long xp = p == null ? 0 : p.getXpTotal();
        long rp = p == null ? 0 : p.getRankPoints();
        long purchases = paidPurchaseCount(user.getUserId());
        return summary(user, p, xp, rp, purchases, equippedKeys(user), respectPrivacy);
    }

    private Map<String, Object> summary(User u, UserProgress p, long xp, long rp, long purchases,
                                        List<String> equippedKeys, boolean respectPrivacy) {
        int lvl = p == null ? level(xp) : Math.max(level(xp), 1);
        int rankIdx = rankIndex(rp);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("xp", xp);
        m.put("level", lvl);
        m.put("rank", rankName(rankIdx));
        m.put("rank_index", rankIdx);
        m.put("rank_key", rankInfo(rankIdx).get("key"));
        m.put("rank_color", rankInfo(rankIdx).get("color"));
        m.put("rank_points", rp);
        m.put("tier", tier(u, xp, purchases));
        m.put("paid_purchases", purchases);
        if (isBadSportActive(u)) {
            m.put("bad_sport", true);
            m.put("bad_sport_until", u.getBadSportUntil() == null ? null : u.getBadSportUntil().toString());
        }
        if (respectPrivacy && !u.isGamificationVisible()) {
            m.put("hidden", true);
            m.put("badges", List.of());
            return m;
        }
        if (!u.isGamificationVisible()) m.put("hidden", true);
        m.put("badges", equippedBadgeSummaries(equippedKeys));
        m.put("banner_key", u.getBannerKey());
        m.put("character_key", u.getCharacterKey());
        m.put("frame_key", u.getFrameKey());
        m.put("verified", u.isVerified());
        m.put("developer", u.isDeveloperTag());
        return m;
    }

    /** Community trust tier: 5 admin / 4 legend / 3 veteran / 2 buyer / 1 starter / 0 blocked. */
    @Transactional(readOnly = true)
    public int tier(User user, long xp, long paidPurchases) {
        if (user == null) return 0;
        if (user.isAdmin() || user.isSuperAdmin() || user.isOwner()) return 5;
        if (paidPurchases >= setting(TIER4_PURCHASES, 3L) && xp >= setting(TIER4_XP, 3500L)) return 4;
        if (paidPurchases >= setting(TIER3_PURCHASES, 2L) && xp >= setting(TIER3_XP, 1200L)) return 3;
        if (paidPurchases >= setting(TIER2_PURCHASES, 1L)) return 2;
        if (level(xp) >= setting(TIER1_LEVEL, 3L)) return 1;
        return 0;
    }

    public long cooldownSeconds(int tier) {
        return switch (tier) {
            case 5 -> 0;
            case 4 -> setting(COOLDOWN_TIER4_HOURS, 6L) * 3600;
            case 3 -> setting(COOLDOWN_TIER3_HOURS, 48L) * 3600;
            case 2 -> setting(COOLDOWN_TIER2_HOURS, 168L) * 3600;
            case 1 -> setting(COOLDOWN_TIER1_HOURS, 168L) * 3600;
            default -> Long.MAX_VALUE;
        };
    }

    public int starTier() { return (int) setting(STAR_TIER, 3L); }

    public long customBannerLevel() { return setting(BANNER_CUSTOM_LEVEL, 1000L); }

    public Map<String, Object> bannerCatalog(long xp) {
        long lvl = level(xp);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : BANNERS.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", entry.getKey());
            row.put("required_level", entry.getValue());
            row.put("unlocked", lvl >= entry.getValue());
            items.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("level", lvl);
        result.put("custom_unlocked", lvl >= customBannerLevel());
        result.put("custom_required_level", customBannerLevel());
        return result;
    }

    public Map<String, Long> communitySettings() {
        Map<String, Long> result = new LinkedHashMap<>();
        result.put(TIER1_LEVEL, setting(TIER1_LEVEL, 3L));
        result.put(TIER2_PURCHASES, setting(TIER2_PURCHASES, 1L));
        result.put(TIER3_XP, setting(TIER3_XP, 1200L));
        result.put(TIER3_PURCHASES, setting(TIER3_PURCHASES, 2L));
        result.put(TIER4_XP, setting(TIER4_XP, 3500L));
        result.put(TIER4_PURCHASES, setting(TIER4_PURCHASES, 3L));
        result.put(COOLDOWN_TIER1_HOURS, setting(COOLDOWN_TIER1_HOURS, 168L));
        result.put(COOLDOWN_TIER2_HOURS, setting(COOLDOWN_TIER2_HOURS, 168L));
        result.put(COOLDOWN_TIER3_HOURS, setting(COOLDOWN_TIER3_HOURS, 48L));
        result.put(COOLDOWN_TIER4_HOURS, setting(COOLDOWN_TIER4_HOURS, 6L));
        result.put(STAR_TIER, (long) starTier());
        result.put(BANNER_CUSTOM_LEVEL, customBannerLevel());
        return result;
    }

    public void updateCommunitySettings(Map<String, Long> values, Long adminId) {
        Set<String> allowed = communitySettings().keySet();
        for (Map.Entry<String, Long> entry : values.entrySet()) {
            if (!allowed.contains(entry.getKey()) || entry.getValue() == null) continue;
            settings.setLong(entry.getKey(), Math.max(0, entry.getValue()), adminId);
        }
    }

    public long setting(String key, Long fallback) {
        return settings.getLong(key, fallback);
    }

    // ==================================================================
    // XP / RP awarding engine
    // ==================================================================

    /**
     * Award XP/RP. Deduplicated by (userId, sourceKey): a repeated call with the
     * same sourceKey is silently ignored, which makes one-shot hooks idempotent.
     */
    @Transactional
    public void award(Long userId, String source, String sourceKey, int xp, int rp, String reason) {
        if (userId == null || (xp <= 0 && rp <= 0)) return;
        String key = sourceKey == null ? source + ":" + UUID.randomUUID() : sourceKey;
        if (key.length() > 160) key = key.substring(0, 160);
        if (xpEvents.existsByUserIdAndSourceKey(userId, key)) return;
        UserProgress p = progress(userId);
        int oldLevel = p.getLevelReached();
        int oldRank = p.getRankReached();

        p.setXpTotal(Math.max(0, p.getXpTotal() + xp));
        p.setRankPoints(Math.max(0, p.getRankPoints() + rp));
        p.setLastXpAt(Instant.now());
        int newLevel = level(p.getXpTotal());
        int newRank = rankIndex(p.getRankPoints());
        p.setLevelReached(Math.max(p.getLevelReached(), newLevel));
        p.setRankReached(Math.max(p.getRankReached(), newRank));

        // Night-owl tracking: any activity between 02:00-05:00 Tehran time.
        LocalTime now = LocalTime.now(TEHRAN);
        if (now.isAfter(LocalTime.of(2, 0)) && now.isBefore(LocalTime.of(5, 0))) {
            p.setNightActivityCount(p.getNightActivityCount() + 1);
        }
        progressRepo.save(p);

        XpEventLog saved = xpEvents.save(XpEventLog.builder()
                .userId(userId).source(source).sourceKey(key).xp(xp).rp(rp)
                .reason(reason == null ? source : reason)
                .createdAt(Instant.now())
                .build());

        // Tiny "salted" toast over SSE - subtle on purpose (no popup spam).
        try {
            Map<String, Object> toast = new LinkedHashMap<>();
            toast.put("xp", xp);
            toast.put("rp", rp);
            toast.put("reason", saved.getReason());
            toast.put("level", newLevel);
            streams.publishEvent(userId, "xp", toast);
        } catch (RuntimeException ignored) {
            // SSE is best-effort; the log row is the source of truth.
        }

        if (newLevel > oldLevel) onLevelUp(userId, p, oldLevel, newLevel);
        if (newRank > oldRank) onRankUp(userId, p, oldRank, newRank);
    }

    private void onLevelUp(Long userId, UserProgress p, int fromLevel, int toLevel) {
        User user = users.findById(userId).orElse(null);
        if (user == null) return;
        notifications.create(userId, "arena", "لول جدید در آرنا!",
                "به لول " + toLevel + " رسیدی. ادامه بده!",
                "/account/arena", "arena-level:" + userId + ":" + toLevel);

        // Milestone reward rules attached to specific levels.
        for (int lvl = fromLevel + 1; lvl <= toLevel; lvl++) {
            rewards.findByRuleTypeAndRuleKey("level", String.valueOf(lvl))
                    .filter(ArenaReward::isActive)
                    .ifPresent(rule -> grantReward(userId, rule));
            // A discount code every 100 levels, on any product the user wants.
            if (lvl % 100 == 0) grantHundredLevelCode(userId, lvl);
        }
    }

    private void grantHundredLevelCode(Long userId, int level) {
        int percent = (int) Math.max(1, Math.min(100, setting(LEVEL_CODE_PERCENT, 15L)));
        int validDays = (int) Math.max(1, Math.min(365, setting(LEVEL_CODE_VALID_DAYS, 30L)));
        String code = "LVL" + level + "-" + randomCode(6);
        discounts.save(DiscountCode.builder()
                .code(code).percentOff(percent).currency("IRR")
                .maxUses(1).usedCount(0)
                .expiresAt(Instant.now().plus(Duration.ofDays(validDays)))
                .active(true).createdByAdmin("RAYLER_ARENA")
                .note("Level " + level + " milestone reward")
                .allowedUserIds(String.valueOf(userId))
                .allowedPhones("").allowedProductCodes("")
                .build());
        notifications.create(userId, "arena", "کد تخفیف لول " + level,
                "برای رسیدن به لول " + level + " یک کد تخفیف " + percent + "٪ روی هر محصول گرفتی. کد: " + code,
                "/account/arena", "arena-level-code:" + userId + ":" + level);
    }

    private void onRankUp(Long userId, UserProgress p, int fromRank, int toRank) {
        notifications.create(userId, "arena", "رنک جدید: " + rankName(toRank),
                "تلاشت جواب داد - الان رنک «" + rankName(toRank) + "» هستی.",
                "/account/arena", "arena-rank:" + userId + ":" + toRank);
        for (int r = fromRank + 1; r <= toRank; r++) {
            rewards.findByRuleTypeAndRuleKey("rank", String.valueOf(r))
                    .filter(ArenaReward::isActive)
                    .ifPresent(rule -> grantReward(userId, rule));
        }
    }

    /** Grant a reward rule to a user exactly once (unique claim row). */
    @Transactional
    public Map<String, Object> grantReward(Long userId, ArenaReward rule) {
        if (rule == null || !rule.isActive()) return Map.of("ok", false, "reason", "inactive");
        if (rewardClaims.existsByUserIdAndRewardId(userId, rule.getId())) {
            return Map.of("ok", false, "reason", "already_claimed");
        }
        String reference = null;
        String summary = rule.getTitle();
        switch (rule.getGrantType() == null ? "none" : rule.getGrantType()) {
            case "license" -> {
                Map<String, Object> body = new LinkedHashMap<>();
                if (rule.getProductId() != null) body.put("productId", rule.getProductId());
                if (rule.getDurationDays() != null) {
                    body.put("expiresAt", Instant.now().plus(Duration.ofDays(rule.getDurationDays())).toString());
                }
                if (rule.getSeatQuantity() != null) body.put("seatLimit", rule.getSeatQuantity());
                if (rule.getFeaturesJson() != null) body.put("featuresJson", rule.getFeaturesJson());
                body.put("ownerUserId", userId);
                Map<String, Object> created = licenses.adminCreate(body, "RAYLER_ARENA");
                reference = String.valueOf(created.getOrDefault("externalId", created.getOrDefault("id", "")));
                summary = "لایسنس جایزه: " + rule.getTitle();
            }
            case "discount_percent", "discount_amount" -> {
                String code = "ARNA-" + randomCode(6);
                DiscountCode.DiscountCodeBuilder builder = DiscountCode.builder()
                        .code(code).currency("IRR").maxUses(1).usedCount(0)
                        .expiresAt(Instant.now().plus(Duration.ofDays(rule.getCodeValidDays() == null ? 30 : rule.getCodeValidDays())))
                        .active(true).createdByAdmin("RAYLER_ARENA")
                        .note("Arena reward: " + rule.getTitle())
                        .allowedUserIds(String.valueOf(userId))
                        .allowedPhones("").allowedProductCodes("");
                if ("discount_percent".equals(rule.getGrantType())) {
                    builder.percentOff(Math.max(1, Math.min(100, rule.getPercentOff() == null ? 10 : rule.getPercentOff())));
                } else {
                    builder.amountOff(Math.max(0, rule.getAmountOff() == null ? 0 : rule.getAmountOff()));
                }
                discounts.save(builder.build());
                reference = code;
                summary = "کد تخفیف جایزه: " + code;
            }
            default -> { /* cosmetic / none */ }
        }
        rewardClaims.save(ArenaRewardClaim.builder()
                .userId(userId).rewardId(rule.getId())
                .grantType(rule.getGrantType() == null ? "none" : rule.getGrantType())
                .reference(reference).summary(summary)
                .createdAt(Instant.now())
                .build());
        notifications.create(userId, "arena", "جایزه آرنا دریافت شد",
                summary, "/account/arena", "arena-reward:" + userId + ":" + rule.getId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("reference", reference);
        result.put("summary", summary);
        return result;
    }

    public static String randomCode(int length) {
        StringBuilder code = new StringBuilder(length);
        for (int i = 0; i < length; i++) code.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        return code.toString();
    }

    // ==================================================================
    // Event hooks (tasks + badges + specific awards)
    // ==================================================================

    /**
     * Record an activity event. Advances matching tasks and (for some events)
     * awards direct XP. Call sites: purchase paid, thread/reply/comment/review
     * published, like received, login, referral, usage minutes.
     */
    @Transactional
    public void onEvent(Long userId, String eventKey) {
        onEvent(userId, eventKey, 1);
    }

    @Transactional
    public void onEvent(Long userId, String eventKey, long count) {
        if (userId == null || eventKey == null || count <= 0) return;
        advanceTasks(userId, eventKey, count);
        // Badges are cheap to re-evaluate; run after the event is recorded.
        checkBadges(userId);
    }

    /** Direct award shortcuts used by the integration points. */
    public void onPaidOrder(Long userId, long amountRials, String orderExternalId) {
        award(userId, "purchase", "order:" + orderExternalId,
                (int) Math.max(0, setting(XP_PURCHASE, 100L)),
                (int) Math.max(0, setting(RP_PURCHASE, 200L)),
                "خرید محصول");
        UserProgress p = progress(userId);
        p.setTotalSpentRials(p.getTotalSpentRials() + Math.max(0, amountRials));
        progressRepo.save(p);
        onEvent(userId, "purchase");
    }

    public void onThreadCreated(Long userId, String threadExternalId) {
        award(userId, "thread", "thread:" + threadExternalId,
                (int) Math.max(0, setting(XP_THREAD, 25L)), 0, "گفتگوی جدید در کامیونیتی");
        onEvent(userId, "thread");
    }

    public void onReplyPublished(Long userId, String replyExternalId) {
        award(userId, "reply", "reply:" + replyExternalId,
                (int) Math.max(0, setting(XP_REPLY, 8L)), 0, "پاسخ در کامیونیتی");
        onEvent(userId, "reply");
    }

    public void onCommentApproved(Long userId, String commentKey) {
        award(userId, "comment", "comment:" + commentKey,
                (int) Math.max(0, setting(XP_COMMENT, 8L)), 0, "دیدگاه تاییدشده در Intel");
        onEvent(userId, "comment");
    }

    public void onReviewApproved(Long userId, String reviewKey) {
        award(userId, "review", "review:" + reviewKey,
                (int) Math.max(0, setting(XP_REVIEW, 12L)), 0, "نقد منتشرشده محصول");
        onEvent(userId, "review");
    }

    /** Called when someone likes content authored by userId. */
    public void onLikeReceived(Long userId, String targetType, String targetId, Long likerId) {
        if (userId == null || userId.equals(likerId)) return;
        UserProgress p = progress(userId);
        p.setLikesReceived(p.getLikesReceived() + 1);
        progressRepo.save(p);
        award(userId, "comment_like", "like:" + targetType + ":" + targetId,
                (int) Math.max(0, setting(XP_COMMENT_LIKE, 4L)), 0, "لایک روی محتوای تو");
        onEvent(userId, "like_received");
    }

    public void onReferralQualified(Long referrerId, long conversionId) {
        award(referrerId, "referral", "referral:" + conversionId,
                (int) Math.max(0, setting(XP_REFERRAL, 150L)),
                (int) Math.max(0, setting(RP_REFERRAL, 300L)),
                "دعوت موفق یک دوست");
        onEvent(referrerId, "referral");
    }

    /** Daily login tick: streak bookkeeping + login task. */
    @Transactional
    public void onLogin(Long userId) {
        UserProgress p = progress(userId);
        String today = LocalDate.now(TEHRAN).toString();
        if (today.equals(p.getLastLoginDate())) return;
        String yesterday = LocalDate.now(TEHRAN).minusDays(1).toString();
        p.setLoginStreak(yesterday.equals(p.getLastLoginDate()) ? p.getLoginStreak() + 1 : 1);
        p.setLastLoginDate(today);
        progressRepo.save(p);
        onEvent(userId, "login");
    }

    /** Product usage minutes (from license heartbeats) - feeds usage tasks + RP steps. */
    @Transactional
    public void addUsageMinutes(Long userId, String productCode, long minutes) {
        if (userId == null || productCode == null || minutes <= 0) return;
        ProductUsageStat stat = usageStats.findByUserIdAndProductCode(userId, productCode).orElse(null);
        if (stat == null) {
            stat = usageStats.save(ProductUsageStat.builder().userId(userId).productCode(productCode).build());
        }
        long before = stat.getMinutesTotal();
        stat.setMinutesTotal(before + minutes);
        stat.setLastHeartbeatAt(Instant.now());
        usageStats.save(stat);

        long stepHours = Math.max(1, setting(USAGE_STEP_HOURS, 50L));
        long stepMinutes = stepHours * 60;
        long beforeStep = before / stepMinutes;
        long afterStep = stat.getMinutesTotal() / stepMinutes;
        if (afterStep > beforeStep) {
            award(userId, "usage", "usage:" + productCode + ":" + afterStep,
                    0, (int) Math.max(0, setting(RP_USAGE_STEP, 100L)),
                    stepHours + " ساعت استفاده از " + productCode);
        }
        onEvent(userId, "usage_minutes", minutes);
    }

    /**
     * Secret easter-egg hunt (configurable code). Admin can edit the code at
     * any time, attach a short hint sentence, cap the number of winners and
     * set the reward (XP + RP). Reward is granted once per account; the badge
     * "code-hunter" unlocks alongside it.
     */
    @Transactional
    public Map<String, Object> easterEgg(Long userId, String code) {
        String expected = settings.getText("arena.easter_egg_code");
        if (expected == null || expected.isBlank()) expected = "blackice";
        if (!expected.equalsIgnoreCase(code == null ? "" : code.trim())) {
            return Map.of("ok", true, "unlocked", false);
        }
        long maxClaims = Math.max(0, setting("arena.easter_egg_max_claims", 0L)); // 0 = unlimited
        if (maxClaims > 0 && easterEggClaimedCount() >= maxClaims) {
            return Map.of("ok", true, "unlocked", false, "reason", "easter_egg_ended");
        }
        int rewardXp = (int) Math.max(0, setting("arena.easter_egg_reward_xp", 400L));
        int rewardRp = (int) Math.max(0, setting("arena.easter_egg_reward_rp", 150L));
        award(userId, "easter_egg", "easter-egg:claim", rewardXp, rewardRp, "شکارچی کد - کد مخفی پیدا شد!");
        BadgeDef badge = badgeDefs.findByBadgeKey("code-hunter").orElse(null);
        if (badge != null) earnBadge(userId, badge);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("unlocked", true);
        result.put("xp", rewardXp);
        result.put("rp", rewardRp);
        return result;
    }

    /** Distinct accounts that already claimed the easter egg (XP log is the ledger). */
    public long easterEggClaimedCount() {
        return em.createQuery(
                "select count(distinct e.userId) from com.rayler.domain.gamification.XpEventLog e where e.source = 'easter_egg'",
                Long.class).getSingleResult();
    }

    public Map<String, Object> easterEggConfig() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", settings.getText("arena.easter_egg_code"));
        m.put("hint", settings.getText("arena.easter_egg_hint"));
        m.put("max_claims", Math.max(0, setting("arena.easter_egg_max_claims", 0L)));
        m.put("reward_xp", Math.max(0, setting("arena.easter_egg_reward_xp", 400L)));
        m.put("reward_rp", Math.max(0, setting("arena.easter_egg_reward_rp", 150L)));
        m.put("claimed", easterEggClaimedCount());
        return m;
    }

    public void updateEasterEggConfig(Map<String, Object> body, Long adminId) {
        if (body.containsKey("code")) {
            String code = String.valueOf(body.get("code") == null ? "" : body.get("code")).trim();
            if (code.length() > 64) throw new IllegalArgumentException("easter_egg_code_too_long");
            settings.setText("arena.easter_egg_code", code, adminId);
        }
        if (body.containsKey("hint")) {
            String hint = String.valueOf(body.get("hint") == null ? "" : body.get("hint")).trim();
            settings.setText("arena.easter_egg_hint", hint, adminId);
        }
        if (body.containsKey("max_claims")) settings.setLong("arena.easter_egg_max_claims", Math.max(0, parseLongValue(body.get("max_claims"))), adminId);
        if (body.containsKey("reward_xp")) settings.setLong("arena.easter_egg_reward_xp", Math.max(0, parseLongValue(body.get("reward_xp"))), adminId);
        if (body.containsKey("reward_rp")) settings.setLong("arena.easter_egg_reward_rp", Math.max(0, parseLongValue(body.get("reward_rp"))), adminId);
    }

    private static long parseLongValue(Object value) {
        try { return Long.parseLong(String.valueOf(value).trim()); } catch (Exception e) { return 0L; }
    }

    /** Owner-configurable bad-sport policy for staff accounts. */
    public Map<String, Object> badSportPolicyConfig() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("admin_exempt", Math.max(0, setting("arena.badsport.admin_exempt", 1L)) == 1);
        m.put("admin_included", settings.getText("arena.badsport.admin_included"));
        return m;
    }

    public void updateBadSportPolicyConfig(Map<String, Object> body, Long adminId) {
        if (body.containsKey("admin_exempt")) {
            settings.setLong("arena.badsport.admin_exempt", Boolean.parseBoolean(String.valueOf(body.get("admin_exempt"))) ? 1L : 0L, adminId);
        }
        if (body.containsKey("admin_included")) {
            String csv = String.valueOf(body.get("admin_included") == null ? "" : body.get("admin_included")).trim();
            settings.setText("arena.badsport.admin_included", csv, adminId);
        }
    }

    /** user ids explicitly included by the owner in bad-sport automation. */
    public java.util.Set<Long> badSportIncludedAdminIds() {
        String csv = settings.getText("arena.badsport.admin_included");
        if (csv == null || csv.isBlank()) return java.util.Set.of();
        java.util.Set<Long> ids = new java.util.HashSet<>();
        for (String part : csv.split(",")) {
            try { ids.add(Long.parseLong(part.trim())); } catch (Exception ignored) { }
        }
        return ids;
    }

    /** Level-curve guide for the owner: XP needed per level and how the difficulty grows. */
    public List<Map<String, Object>> levelGuide() {
        long base = Math.max(10, setting(LEVEL_BASE, 45L));
        double exponent = Math.max(1.0, setting(LEVEL_EXPONENT, 118L) / 100.0);
        int[] samples = {1, 2, 3, 5, 8, 10, 15, 20, 25, 30, 40, 50, 65, 80, 100, 120, 160, 200, 250, 300, 400, 500, 750, 1000, 1500, 2000, 3000, 5000};
        List<Map<String, Object>> rows = new ArrayList<>();
        long previous = 0;
        long previousSpan = 0;
        for (int lvl : samples) {
            long cumulative = xpForLevel(lvl);
            long span = Math.max(0, cumulative - xpForLevel(Math.max(1, lvl - 1)));
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("level", lvl);
            row.put("cumulative_xp", cumulative);
            row.put("level_span_xp", span);
            row.put("delta_vs_previous", Math.max(0, cumulative - previous));
            // Difficulty is the XP needed for this level compared with the
            // previous sampled level's own span, not cumulative lifetime XP.
            row.put("growth_factor", previousSpan <= 0 ? null : Math.round((double) span / previousSpan * 100.0) / 100.0);
            previous = cumulative;
            if (span > 0) previousSpan = span;
            rows.add(row);
        }
        return rows;
    }

    // ==================================================================
    // Task engine
    // ==================================================================

    private void advanceTasks(Long userId, String eventKey, long count) {
        List<TaskDef> tasks = taskDefs.findAllByActiveTrueOrderBySortOrderAscIdAsc();
        if (tasks.isEmpty()) return;
        for (TaskDef task : tasks) {
            if (!task.getEventKey().equals(eventKey)) continue;
            String period = periodKey(task.getTaskType());
            TaskProgress tp = taskProgress.findByUserIdAndTaskKeyAndPeriodKey(userId, task.getTaskKey(), period).orElse(null);
            if (tp == null) {
                tp = taskProgress.save(TaskProgress.builder()
                        .userId(userId).taskKey(task.getTaskKey()).periodKey(period).progress(0)
                        .build());
            }
            if (tp.getGrantedAt() != null) continue; // already rewarded this period
            int newProgress = (int) Math.min(task.getTargetCount(), tp.getProgress() + count);
            tp.setProgress(newProgress);
            if (newProgress >= task.getTargetCount() && tp.getCompletedAt() == null) {
                tp.setCompletedAt(Instant.now());
                tp.setGrantedAt(Instant.now());
                taskProgress.save(tp);
                award(userId, "task", "task:" + task.getTaskKey() + ":" + period,
                        task.getXpReward(), task.getRpReward(), "تسک: " + task.getTitle());
                notifications.create(userId, "arena", "تسک کامل شد",
                        "«" + task.getTitle() + "» تکمیل شد و پاداشش دریافت شد.",
                        "/account/arena", "arena-task:" + userId + ":" + task.getTaskKey() + ":" + period);
            } else {
                taskProgress.save(tp);
            }
        }
    }

    /** Period bucket key: "" for one-time, date/week/month strings otherwise. */
    public static String periodKey(String taskType) {
        LocalDate today = LocalDate.now(TEHRAN);
        return switch (taskType == null ? "one_time" : taskType) {
            case "daily" -> today.toString();
            case "weekly" -> today.getYear() + "-W" + String.format("%02d", today.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear()));
            case "monthly" -> today.getYear() + "-" + String.format("%02d", today.getMonthValue());
            default -> "";
        };
    }

    // ==================================================================
    // Badges
    // ==================================================================

    /** Evaluate all badge triggers for a user; newly earned badges are persisted + rewarded. */
    @Transactional
    public List<String> checkBadges(Long userId) {
        User user = users.findById(userId).orElse(null);
        if (user == null) return List.of();
        List<String> earnedNow = new ArrayList<>();
        for (BadgeDef badge : badgeDefs.findAllByActiveTrueOrderBySortOrderAscIdAsc()) {
            if (userBadges.existsByUserIdAndBadgeKey(userId, badge.getBadgeKey())) continue;
            if (badgeTriggerMet(user, badge)) {
                earnBadge(userId, badge);
                earnedNow.add(badge.getBadgeKey());
            }
        }
        return earnedNow;
    }

    private boolean badgeTriggerMet(User user, BadgeDef badge) {
        Long userId = user.getUserId();
        String trigger = badge.getTriggerKey() == null ? "" : badge.getTriggerKey();
        long threshold = Math.max(1, badge.getTriggerThreshold());
        long value = switch (trigger) {
            case "purchases" -> paidPurchaseCount(userId);
            case "threads" -> em.createQuery(
                            "select count(t.id) from com.rayler.domain.community.CommunityThread t where t.authorUserId = :id", Long.class)
                    .setParameter("id", userId).getSingleResult();
            case "replies" -> em.createQuery(
                            "select count(r.id) from com.rayler.domain.community.CommunityReply r where r.authorUserId = :id and r.status = 'published'", Long.class)
                    .setParameter("id", userId).getSingleResult();
            case "intel_comments" -> em.createQuery(
                            "select count(c.id) from com.rayler.domain.news.NewsComment c where c.userId = :id and c.status = 'approved'", Long.class)
                    .setParameter("id", userId).getSingleResult();
            case "reviews" -> em.createQuery(
                            "select count(r.id) from com.rayler.domain.review.ProductReview r where r.userId = :id and r.status = 'published'", Long.class)
                    .setParameter("id", userId).getSingleResult();
            case "likes_received" -> progressRepo.findByUserId(userId).map(UserProgress::getLikesReceived).orElse(0L);
            case "total_spent" -> progressRepo.findByUserId(userId).map(UserProgress::getTotalSpentRials).orElse(0L);
            case "night_activity" -> progressRepo.findByUserId(userId).map(UserProgress::getNightActivityCount).orElse(0);
            case "login_streak" -> progressRepo.findByUserId(userId).map(UserProgress::getLoginStreak).orElse(0);
            case "account_age_days" -> user.getCreatedAt() == null ? 0
                    : Duration.between(user.getCreatedAt(), Instant.now()).toDays();
            case "referral_count" -> referrals.countByReferrerUserId(userId);
            default -> 0L;
        };
        return value >= threshold;
    }

    /** Persist a badge + notify + run its attached reward. */
    @Transactional
    public void earnBadge(Long userId, BadgeDef badge) {
        if (userBadges.existsByUserIdAndBadgeKey(userId, badge.getBadgeKey())) return;
        userBadges.save(UserBadge.builder().userId(userId).badgeKey(badge.getBadgeKey()).earnedAt(Instant.now()).build());
        notifications.create(userId, "arena", "نشان جدید: " + badge.getTitle(),
                "نشان «" + badge.getTitle() + "» رو باز کردی.",
                "/account/arena", "arena-badge:" + userId + ":" + badge.getBadgeKey());
        rewards.findByRuleTypeAndRuleKey("badge", badge.getBadgeKey())
                .filter(ArenaReward::isActive)
                .ifPresent(rule -> grantReward(userId, rule));
    }

    public List<String> equippedKeys(User user) {
        if (user == null || user.getEquippedBadges() == null || user.getEquippedBadges().isBlank()) return List.of();
        return Arrays.stream(user.getEquippedBadges().split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).limit(2).toList();
    }

    private Map<Long, List<String>> equippedBadgeMap(List<Long> userIds) {
        Map<Long, List<String>> result = new HashMap<>();
        for (User u : users.findAllById(userIds)) result.put(u.getUserId(), equippedKeys(u));
        return result;
    }

    /** Equipped badge summaries rendered on author chips (max 2). */
    public List<Map<String, Object>> equippedBadgeSummaries(List<String> keys) {
        if (keys == null || keys.isEmpty()) return List.of();
        List<Map<String, Object>> items = new ArrayList<>();
        for (String key : keys) {
            BadgeDef def = badgeDefs.findByBadgeKey(key).orElse(null);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", key);
            row.put("title_fa", def == null ? key : def.getTitle());
            row.put("title_en", def == null ? key : def.getTitle());
            row.put("icon", def == null || def.getIconKey() == null ? "medal" : def.getIconKey());
            items.add(row);
        }
        return items;
    }

    /** Equip up to two earned badges ("" clears the showcase). */
    @Transactional
    public Map<String, Object> equipBadges(Long userId, List<String> keys) {
        User user = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        List<String> clean = keys == null ? List.of() : keys.stream()
                .filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).distinct().limit(2).toList();
        for (String key : clean) {
            if (!userBadges.existsByUserIdAndBadgeKey(userId, key)) {
                throw new IllegalArgumentException("badge_not_earned:" + key);
            }
        }
        user.setEquippedBadges(String.join(",", clean));
        users.save(user);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("equipped", clean);
        return result;
    }

    // ==================================================================
    // Profile customization
    // ==================================================================

    @Transactional
    public Map<String, Object> customize(Long userId, String bannerKey, String bannerUrl,
                                         String characterKey, String frameKey) {
        User user = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        UserProgress p = progress(userId);
        int level = Math.max(level(p.getXpTotal()), p.getLevelReached());

        if (bannerKey != null) {
            if ("custom".equals(bannerKey)) {
                if (level < customBannerLevel()) throw new IllegalArgumentException("banner_custom_locked");
                if (bannerUrl == null || bannerUrl.isBlank()) throw new IllegalArgumentException("banner_url_required");
                user.setBannerKey("custom");
                user.setBannerUrl(bannerUrl.length() > 512 ? bannerUrl.substring(0, 512) : bannerUrl);
            } else if (bannerKey.isBlank()) {
                user.setBannerKey("aurora");
                user.setBannerUrl(null);
            } else {
                Integer required = BANNERS.get(bannerKey);
                if (required == null) throw new IllegalArgumentException("banner_unknown");
                if (level < required) throw new IllegalArgumentException("banner_locked:" + bannerKey);
                user.setBannerKey(bannerKey);
                user.setBannerUrl(null);
            }
        }
        if (characterKey != null) {
            if (characterKey.isBlank()) {
                user.setCharacterKey("");
            } else {
                Integer required = CHARACTERS.get(characterKey);
                if (required == null) throw new IllegalArgumentException("character_unknown");
                if (level < required) throw new IllegalArgumentException("character_locked:" + characterKey);
                user.setCharacterKey(characterKey);
            }
        }
        if (frameKey != null) {
            if (frameKey.isBlank()) {
                user.setFrameKey("");
            } else {
                Integer required = FRAMES.get(frameKey);
                if (required == null) throw new IllegalArgumentException("frame_unknown");
                if (level < required) throw new IllegalArgumentException("frame_locked:" + frameKey);
                user.setFrameKey(frameKey);
            }
        }
        users.save(user);
        return customizationView(user, level);
    }

    public Map<String, Object> customizationView(User user, int level) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("banner_key", user.getBannerKey());
        m.put("banner_url", "custom".equals(user.getBannerKey()) ? user.getBannerUrl() : null);
        m.put("character_key", user.getCharacterKey());
        m.put("frame_key", user.getFrameKey());
        m.put("level", level);
        m.put("banner_custom_unlocked", level >= customBannerLevel());
        return m;
    }

    // ==================================================================
    // Bad sport helpers
    // ==================================================================

    public static boolean isBadSportActive(User user) {
        if (user == null || !user.isBadSport()) return false;
        return user.getBadSportUntil() == null || user.getBadSportUntil().isAfter(Instant.now());
    }

    // ==================================================================
    // Full profile payload (/v1/gamification/me)
    // ==================================================================

    @Transactional(readOnly = true)
    public Map<String, Object> fullProfile(Long userId) {
        User user = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        UserProgress p = progress(userId);
        int level = Math.max(level(p.getXpTotal()), p.getLevelReached());
        int rankIdx = rankIndex(p.getRankPoints());

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("xp", p.getXpTotal());
        m.put("level", level);
        m.put("xp_for_level", xpForLevel(level));
        m.put("xp_for_next_level", xpForLevel(level + 1));
        m.put("xp_progress", Math.max(0, p.getXpTotal() - xpForLevel(level)));
        m.put("xp_level_span", Math.max(1, xpForLevel(level + 1) - xpForLevel(level)));
        m.put("rank_points", p.getRankPoints());
        m.put("rank_index", rankIdx);
        Map<String, Object> rank = new LinkedHashMap<>(rankInfo(rankIdx));
        if (rankIdx < 7) {
            long nextThreshold = rankThreshold(rankIdx + 1);
            rank.put("next_rp", nextThreshold);
            rank.put("rp_progress", Math.max(0, p.getRankPoints() - rankThreshold(rankIdx)));
            rank.put("rp_span", Math.max(1, nextThreshold - rankThreshold(rankIdx)));
        }
        m.put("rank", rank);
        m.put("rank_ladder", rankLadder(p.getRankPoints()));
        m.put("login_streak", p.getLoginStreak());
        m.put("likes_received", p.getLikesReceived());
        m.put("total_spent_rials", p.getTotalSpentRials());
        m.put("visible", user.isGamificationVisible());
        m.put("bad_sport", isBadSportActive(user));
        m.put("bad_sport_until", user.getBadSportUntil() == null ? null : user.getBadSportUntil().toString());
        m.put("bad_sport_reason", user.getBadSportReason());
        m.put("strikes", user.getBadSportStrikes());
        m.put("warnings", moderationWarnings(user.getUserId()));
        m.put("customization", customizationView(user, level));

        // Badges: earned are detailed; locked stay mysterious.
        List<Map<String, Object>> badgeItems = new ArrayList<>();
        List<String> equipped = equippedKeys(user);
        Set<String> earned = new HashSet<>();
        for (UserBadge ub : userBadges.findAllByUserId(userId)) earned.add(ub.getBadgeKey());
        for (BadgeDef def : badgeDefs.findAllByActiveTrueOrderBySortOrderAscIdAsc()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", def.getBadgeKey());
            row.put("icon", def.getIconKey());
            row.put("sort", def.getSortOrder());
            if (earned.contains(def.getBadgeKey())) {
                row.put("earned", true);
                row.put("title", def.getTitle());
                row.put("description", def.getDescription());
                row.put("equipped", equipped.contains(def.getBadgeKey()));
            } else {
                row.put("earned", false);
                // Secrets stay secret: no title, no description, no hint.
            }
            badgeItems.add(row);
        }
        m.put("badges", badgeItems);
        m.put("equipped_badges", equipped);

        // Tasks with live progress.
        Map<String, TaskProgress> live = new HashMap<>();
        for (TaskProgress tp : taskProgress.findAllByUserId(userId)) {
            if (tp.getPeriodKey().isEmpty() || tp.getPeriodKey().equals(periodKey("daily"))
                    || tp.getPeriodKey().equals(periodKey("weekly")) || tp.getPeriodKey().equals(periodKey("monthly"))) {
                live.put(tp.getTaskKey(), tp);
            }
        }
        List<Map<String, Object>> taskItems = new ArrayList<>();
        for (TaskDef def : taskDefs.findAllByActiveTrueOrderBySortOrderAscIdAsc()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", def.getTaskKey());
            row.put("title", def.getTitle());
            row.put("description", def.getDescription());
            row.put("type", def.getTaskType());
            row.put("target", def.getTargetCount());
            row.put("xp", def.getXpReward());
            row.put("rp", def.getRpReward());
            TaskProgress tp = live.get(def.getTaskKey());
            row.put("progress", tp == null ? 0 : tp.getProgress());
            row.put("completed", tp != null && tp.getCompletedAt() != null);
            taskItems.add(row);
        }
        m.put("tasks", taskItems);

        // Upcoming milestone rewards.
        List<Map<String, Object>> upcoming = new ArrayList<>();
        for (ArenaReward rule : rewards.findAllByActiveTrue()) {
            if (rewardClaims.existsByUserIdAndRewardId(userId, rule.getId())) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rule.getExternalId());
            row.put("rule_type", rule.getRuleType());
            row.put("rule_key", rule.getRuleKey());
            row.put("title", rule.getTitle());
            row.put("grant_type", rule.getGrantType());
            if ("level".equals(rule.getRuleType())) {
                int target = Integer.parseInt(rule.getRuleKey());
                row.put("reached", level >= target);
                row.put("progress", Math.min(1.0, (double) Math.max(0, p.getXpTotal() - xpForLevel(Math.max(1, target - 1)))
                        / Math.max(1, xpForLevel(target) - xpForLevel(Math.max(1, target - 1)))));
            } else if ("rank".equals(rule.getRuleType())) {
                int target = Integer.parseInt(rule.getRuleKey());
                row.put("reached", rankIdx >= target);
                row.put("progress", Math.min(1.0, (double) p.getRankPoints() / Math.max(1, rankThreshold(target))));
            } else {
                row.put("reached", earned.contains(rule.getRuleKey()));
            }
            upcoming.add(row);
        }
        upcoming.sort(Comparator.comparing(r -> String.valueOf(r.get("rule_type")) + String.valueOf(r.get("rule_key"))));
        m.put("upcoming_rewards", upcoming);

        // Reward history.
        List<Map<String, Object>> history = new ArrayList<>();
        for (ArenaRewardClaim claim : rewardClaims.findAllByUserIdOrderByCreatedAtDesc(userId)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("grant_type", claim.getGrantType());
            row.put("reference", claim.getReference());
            row.put("summary", claim.getSummary());
            row.put("created_at", claim.getCreatedAt() == null ? null : claim.getCreatedAt().toString());
            history.add(row);
        }
        m.put("reward_history", history);

        // Unlock catalogs (banners / characters / frames).
        m.put("banners", bannerCatalog(p.getXpTotal()));
        m.put("characters", unlockCatalog(CHARACTERS, level));
        m.put("frames", unlockCatalog(FRAMES, level));

        // Usage stats per product.
        List<Map<String, Object>> usage = usageStats.findAllByUserId(userId).stream()
                .map(stat -> Map.<String, Object>of(
                        "product_code", stat.getProductCode(),
                        "hours", stat.getMinutesTotal() / 60.0,
                        "minutes", stat.getMinutesTotal()))
                .toList();
        m.put("usage", usage);
        return m;
    }

    /** The user's own moderation history (warnings + bad-sport incidents), newest first. */
    private List<Map<String, Object>> moderationWarnings(Long userId) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (BadSportIncident incident : badSportIncidents.findAllByUserIdOrderByCreatedAtDesc(userId)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("source", incident.getSource());
            row.put("reason", incident.getReason());
            row.put("action", incident.getAction());
            row.put("expires_at", incident.getExpiresAt() == null ? null : incident.getExpiresAt().toString());
            row.put("created_at", incident.getCreatedAt() == null ? null : incident.getCreatedAt().toString());
            rows.add(row);
            if (rows.size() >= 12) break;
        }
        return rows;
    }

    private List<Map<String, Object>> unlockCatalog(LinkedHashMap<String, Integer> catalog, int level) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : catalog.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", entry.getKey());
            row.put("required_level", entry.getValue());
            row.put("unlocked", level >= entry.getValue());
            items.add(row);
        }
        return items;
    }

    public List<Map<String, Object>> rankLadder(long rankPoints) {
        List<Map<String, Object>> ladder = new ArrayList<>();
        for (Map<String, Object> rank : RANKS) {
            Map<String, Object> row = new LinkedHashMap<>(rank);
            int index = (int) rank.get("index");
            long threshold = rankThreshold(index);
            row.put("rp", threshold);
            row.put("current", rankPoints >= threshold && (index == 7 || rankPoints < rankThreshold(index + 1)));
            row.put("reached", rankPoints >= threshold);
            ladder.add(row);
        }
        return ladder;
    }

    /** Recent XP events for the toast feed (polled by the client). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> feed(Long userId, Long afterId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 25));
        long after = afterId == null ? Math.max(0, latestEventId(userId) - 12) : afterId;
        List<Map<String, Object>> items = new ArrayList<>();
        for (XpEventLog event : xpEvents.findAllByUserIdAndIdGreaterThanOrderByIdAsc(userId, after,
                org.springframework.data.domain.PageRequest.of(0, safeLimit))) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", event.getId());
            row.put("xp", event.getXp());
            row.put("rp", event.getRp());
            row.put("reason", event.getReason());
            row.put("created_at", event.getCreatedAt() == null ? null : event.getCreatedAt().toString());
            items.add(row);
        }
        return items;
    }

    private long latestEventId(Long userId) {
        return xpEvents.findTopByUserIdOrderByIdDesc(userId).map(XpEventLog::getId).orElse(0L);
    }

    // ==================================================================
    // Internals
    // ==================================================================

    private long paidPurchaseCount(Long userId) {
        return em.createQuery("select count(o.id) from com.rayler.domain.payment.Order o where o.status = 'paid' and o.accountId = :id", Long.class)
                .setParameter("id", userId).getSingleResult();
    }

    /** Legacy derived XP (compatibility migration + fallback when no progress row exists). */
    private long legacyXp(Map<String, Long> s) {
        if (s == null || s.isEmpty()) return 0;
        long purchases = s.getOrDefault("purchases", 0L);
        long threads = s.getOrDefault("threads", 0L);
        long replies = s.getOrDefault("replies", 0L);
        long comments = s.getOrDefault("comments", 0L);
        long reviews = s.getOrDefault("reviews", 0L);
        long referralXp = s.getOrDefault("referral_xp", 0L);
        long xpPurchase = setting(XP_PURCHASE, 100L);
        long xpThread = setting(XP_THREAD, 25L);
        long xpReply = setting(XP_REPLY, 8L);
        long xpComment = setting(XP_COMMENT, 8L);
        long xpReview = setting(XP_REVIEW, 12L);
        return purchases * xpPurchase + threads * xpThread + replies * xpReply
                + comments * xpComment + reviews * xpReview + referralXp
                + (replies / 3L) * 24L + (comments / 5L) * 30L + (reviews / 2L) * 24L;
    }

    /** Group-by activity counts for many users in one round-trip per metric. */
    private Map<Long, Map<String, Long>> bulkStats(List<Long> userIds) {
        Map<Long, Map<String, Long>> result = new HashMap<>();
        for (Long id : userIds) result.put(id, new HashMap<>());
        ingest(result, "purchases", "select o.accountId, count(o.id) from com.rayler.domain.payment.Order o where o.status='paid' and o.accountId in :ids group by o.accountId", userIds);
        ingest(result, "threads", "select t.authorUserId, count(t.id) from com.rayler.domain.community.CommunityThread t where t.authorUserId in :ids group by t.authorUserId", userIds);
        ingest(result, "replies", "select r.authorUserId, count(r.id) from com.rayler.domain.community.CommunityReply r where r.status='published' and r.authorUserId in :ids group by r.authorUserId", userIds);
        ingest(result, "comments", "select c.userId, count(c.id) from com.rayler.domain.news.NewsComment c where c.status='approved' and c.userId in :ids group by c.userId", userIds);
        ingest(result, "reviews", "select r.userId, count(r.id) from com.rayler.domain.review.ProductReview r where r.status='published' and r.userId in :ids group by r.userId", userIds);
        ingest(result, "referrals", "select r.referrerUserId, count(r.id) from com.rayler.domain.user.ReferralConversion r where r.referrerUserId in :ids group by r.referrerUserId", userIds);
        ingest(result, "referral_xp", "select r.referrerUserId, coalesce(sum(r.xpGranted),0) from com.rayler.domain.user.ReferralConversion r where r.referrerUserId in :ids group by r.referrerUserId", userIds);
        ingest(result, "spent_rials", "select o.accountId, coalesce(sum(o.totalAmount),0) from com.rayler.domain.payment.Order o where o.status='paid' and o.accountId in :ids group by o.accountId", userIds);
        ingest(result, "licenses", "select l.ownerUserId, count(l.id) from com.rayler.domain.license.License l where l.source<>'trial' and l.ownerUserId in :ids group by l.ownerUserId", userIds);
        return result;
    }

    private void ingest(Map<Long, Map<String, Long>> target, String key, String jpql, List<Long> ids) {
        List<Object[]> rows = em.createQuery(jpql, Object[].class).setParameter("ids", ids).getResultList();
        for (Object[] row : rows) {
            Long userId = ((Number) row[0]).longValue();
            Map<String, Long> bucket = target.get(userId);
            if (bucket != null) bucket.put(key, ((Number) row[1]).longValue());
        }
    }
}
