package com.rayler.web.admin;

import com.rayler.domain.gamification.*;
import com.rayler.gamification.ArenaService;
import com.rayler.payment.ReferralService;
import com.rayler.security.CurrentUser;
import com.rayler.settings.SettingsService;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

/**
 * Admin console for the Arena: ranks/XP tuning, badges, milestone rewards
 * (with full license configuration), tasks, bad-sport rules and invite settings.
 * Lives under /v1/admin/gamification so the section permission interceptor applies.
 */
@RestController
@RequestMapping("/v1/admin/gamification")
@MiraAuthorize(roles = {"admin", "superuser", "owner"})
public class AdminArenaController {

    private final ArenaService arena;
    private final SettingsService settings;
    private final ReferralService referrals;
    private final BadgeDefRepository badges;
    private final TaskDefRepository tasks;
    private final ArenaRewardRepository rewards;
    private final ModerationWordRepository words;
    private final BadSportIncidentRepository incidents;
    private final UserProgressRepository progress;
    private final CurrentUser current;

    public AdminArenaController(ArenaService arena, SettingsService settings, ReferralService referrals,
                                BadgeDefRepository badges, TaskDefRepository tasks, ArenaRewardRepository rewards,
                                ModerationWordRepository words, BadSportIncidentRepository incidents,
                                UserProgressRepository progress, CurrentUser current) {
        this.arena = arena; this.settings = settings; this.referrals = referrals;
        this.badges = badges; this.tasks = tasks; this.rewards = rewards;
        this.words = words; this.incidents = incidents; this.progress = progress; this.current = current;
    }

    // ------------------------------------------------------------------
    // Overview
    // ------------------------------------------------------------------

    @GetMapping("/overview")
    public Map<String, Object> overview() {
        current.requireAdmin();
        Map<String, Object> m = new LinkedHashMap<>();
        List<UserProgress> rows = progress.findAll();
        long totalXp = rows.stream().mapToLong(UserProgress::getXpTotal).sum();
        m.put("users_with_progress", rows.size());
        m.put("total_xp", totalXp);
        List<Map<String, Object>> rankDistribution = new ArrayList<>();
        for (Map<String, Object> rank : ArenaService.RANKS) {
            int index = (int) rank.get("index");
            long count = rows.stream().filter(p -> arena.rankIndex(p.getRankPoints()) == index).count();
            Map<String, Object> row = new LinkedHashMap<>(rank);
            row.put("users", count);
            rankDistribution.add(row);
        }
        m.put("rank_distribution", rankDistribution);
        m.put("badges", badges.count());
        m.put("tasks", tasks.count());
        m.put("rewards", rewards.count());
        return m;
    }

    // ------------------------------------------------------------------
    // Badges
    // ------------------------------------------------------------------

    @GetMapping("/badges")
    public Map<String, Object> listBadges() {
        current.requireAdmin();
        List<Map<String, Object>> items = new ArrayList<>();
        for (BadgeDef badge : badges.findAllByOrderBySortOrderAscIdAsc()) items.add(badgeMap(badge));
        return Map.of("items", items, "total", items.size());
    }

    @PostMapping("/badges")
    public Map<String, Object> createBadge(@RequestBody Map<String, Object> body) {
        long adminId = current.requireAdmin().getUserId();
        String key = text(body.get("badge_key"));
        if (key == null || !key.matches("[a-z0-9_-]{2,48}")) throw new IllegalArgumentException("badge_key_invalid");
        if (badges.findByBadgeKey(key).isPresent()) throw new IllegalArgumentException("badge_exists");
        BadgeDef badge = BadgeDef.builder()
                .badgeKey(key)
                .title(requiredText(body.get("title"), 120))
                .description(text(body.get("description")))
                .iconKey(orDefault(text(body.get("icon_key")), "medal"))
                .triggerKey(orDefault(text(body.get("trigger_key")), "purchases"))
                .triggerThreshold(intValue(body.get("trigger_threshold"), 1))
                .rewardType(orDefault(text(body.get("reward_type")), "none"))
                .rewardProductId(longValue(body.get("reward_product_id")))
                .rewardDurationDays(intValue(body.get("reward_duration_days")))
                .rewardPercentOff(intValue(body.get("reward_percent_off")))
                .rewardAmountOff(longValue(body.get("reward_amount_off")))
                .sortOrder(intValue(body.get("sort_order"), 100))
                .active(boolValue(body.get("active"), true))
                .build();
        BadgeDef saved = badges.save(badge);
        maybeSyncBadgeReward(saved, adminId);
        return badgeMap(saved);
    }

    @PutMapping("/badges/{id}")
    public Map<String, Object> updateBadge(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        long adminId = current.requireAdmin().getUserId();
        BadgeDef badge = badges.findById(id).orElseThrow(() -> new IllegalArgumentException("badge_not_found"));
        if (body.containsKey("title")) badge.setTitle(requiredText(body.get("title"), 120));
        if (body.containsKey("description")) badge.setDescription(text(body.get("description")));
        if (body.containsKey("icon_key")) badge.setIconKey(orDefault(text(body.get("icon_key")), "medal"));
        if (body.containsKey("trigger_key")) badge.setTriggerKey(orDefault(text(body.get("trigger_key")), "purchases"));
        if (body.containsKey("trigger_threshold")) badge.setTriggerThreshold(intValue(body.get("trigger_threshold"), 1));
        if (body.containsKey("reward_type")) badge.setRewardType(orDefault(text(body.get("reward_type")), "none"));
        if (body.containsKey("reward_product_id")) badge.setRewardProductId(longValue(body.get("reward_product_id")));
        if (body.containsKey("reward_duration_days")) badge.setRewardDurationDays(intValue(body.get("reward_duration_days")));
        if (body.containsKey("reward_percent_off")) badge.setRewardPercentOff(intValue(body.get("reward_percent_off")));
        if (body.containsKey("reward_amount_off")) badge.setRewardAmountOff(longValue(body.get("reward_amount_off")));
        if (body.containsKey("sort_order")) badge.setSortOrder(intValue(body.get("sort_order"), 100));
        if (body.containsKey("active")) badge.setActive(boolValue(body.get("active"), true));
        BadgeDef saved = badges.save(badge);
        maybeSyncBadgeReward(saved, adminId);
        return badgeMap(saved);
    }

    @DeleteMapping("/badges/{id}")
    public Map<String, Object> deleteBadge(@PathVariable Long id) {
        current.requireAdmin();
        BadgeDef badge = badges.findById(id).orElseThrow(() -> new IllegalArgumentException("badge_not_found"));
        rewards.findByRuleTypeAndRuleKey("badge", badge.getBadgeKey()).ifPresent(rewards::delete);
        badges.delete(badge);
        return Map.of("ok", true);
    }

    private void maybeSyncBadgeReward(BadgeDef badge, Long adminId) {
        // Keep the milestone-reward rule attached to this badge in sync so the
        // reward configuration is defined in exactly one place (the badge form).
        String grantType = badge.getRewardType() == null || "none".equals(badge.getRewardType())
                ? "none"
                : "discount_percent".equals(badge.getRewardType()) || "discount_amount".equals(badge.getRewardType())
                ? badge.getRewardType() : "license";
        ArenaReward rule = rewards.findByRuleTypeAndRuleKey("badge", badge.getBadgeKey()).orElse(null);
        if ("none".equals(grantType)) {
            if (rule != null && !"none".equals(rule.getGrantType())) rewards.delete(rule);
            return;
        }
        if (rule == null) {
            rule = ArenaReward.builder()
                    .ruleType("badge").ruleKey(badge.getBadgeKey())
                    .title("نشان: " + badge.getTitle())
                    .grantType(grantType).codeValidDays(30)
                    .createdByAdminId(adminId).active(true)
                    .build();
        }
        rule.setGrantType(grantType);
        rule.setTitle("نشان: " + badge.getTitle());
        rule.setProductId(badge.getRewardProductId());
        rule.setDurationDays(badge.getRewardDurationDays());
        rule.setSeatQuantity(null);
        rule.setPercentOff(badge.getRewardPercentOff());
        rule.setAmountOff(badge.getRewardAmountOff());
        rule.setActive(badge.isActive());
        rewards.save(rule);
    }

    private Map<String, Object> badgeMap(BadgeDef badge) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", badge.getId());
        m.put("badge_key", badge.getBadgeKey());
        m.put("title", badge.getTitle());
        m.put("description", badge.getDescription());
        m.put("icon_key", badge.getIconKey());
        m.put("trigger_key", badge.getTriggerKey());
        m.put("trigger_threshold", badge.getTriggerThreshold());
        m.put("reward_type", badge.getRewardType());
        m.put("reward_product_id", badge.getRewardProductId());
        m.put("reward_duration_days", badge.getRewardDurationDays());
        m.put("reward_percent_off", badge.getRewardPercentOff());
        m.put("reward_amount_off", badge.getRewardAmountOff());
        m.put("sort_order", badge.getSortOrder());
        m.put("active", badge.isActive());
        return m;
    }

    // ------------------------------------------------------------------
    // Milestone rewards (level / rank / badge)
    // ------------------------------------------------------------------

    @GetMapping("/rewards")
    public Map<String, Object> listRewards() {
        current.requireAdmin();
        List<Map<String, Object>> items = new ArrayList<>();
        for (ArenaReward rule : rewards.findAllByOrderByRuleTypeAscRuleKeyAsc()) items.add(rewardMap(rule));
        return Map.of("items", items, "total", items.size());
    }

    @PostMapping("/rewards")
    public Map<String, Object> createReward(@RequestBody Map<String, Object> body) {
        Long adminId = current.requireAdmin().getUserId();
        ArenaReward rule = ArenaReward.builder()
                .ruleType(requiredText(body.get("rule_type"), 16))
                .ruleKey(requiredText(body.get("rule_key"), 64))
                .title(requiredText(body.get("title"), 140))
                .grantType(orDefault(text(body.get("grant_type")), "none"))
                .productId(longValue(body.get("product_id")))
                .durationDays(intValue(body.get("duration_days")))
                .seatQuantity(intValue(body.get("seat_quantity")))
                .featuresJson(text(body.get("features_json")))
                .percentOff(intValue(body.get("percent_off")))
                .amountOff(longValue(body.get("amount_off")))
                .codeValidDays(intValue(body.get("code_valid_days"), 30))
                .createdByAdminId(adminId)
                .active(boolValue(body.get("active"), true))
                .build();
        validateReward(rule);
        ArenaReward saved = rewards.save(rule);
        return rewardMap(saved);
    }

    @PutMapping("/rewards/{id}")
    public Map<String, Object> updateReward(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        ArenaReward rule = rewards.findById(id).orElseThrow(() -> new IllegalArgumentException("reward_not_found"));
        if (body.containsKey("rule_type")) rule.setRuleType(requiredText(body.get("rule_type"), 16));
        if (body.containsKey("rule_key")) rule.setRuleKey(requiredText(body.get("rule_key"), 64));
        if (body.containsKey("title")) rule.setTitle(requiredText(body.get("title"), 140));
        if (body.containsKey("grant_type")) rule.setGrantType(orDefault(text(body.get("grant_type")), "none"));
        if (body.containsKey("product_id")) rule.setProductId(longValue(body.get("product_id")));
        if (body.containsKey("duration_days")) rule.setDurationDays(intValue(body.get("duration_days")));
        if (body.containsKey("seat_quantity")) rule.setSeatQuantity(intValue(body.get("seat_quantity")));
        if (body.containsKey("features_json")) rule.setFeaturesJson(text(body.get("features_json")));
        if (body.containsKey("percent_off")) rule.setPercentOff(intValue(body.get("percent_off")));
        if (body.containsKey("amount_off")) rule.setAmountOff(longValue(body.get("amount_off")));
        if (body.containsKey("code_valid_days")) rule.setCodeValidDays(intValue(body.get("code_valid_days"), 30));
        if (body.containsKey("active")) rule.setActive(boolValue(body.get("active"), true));
        validateReward(rule);
        ArenaReward saved = rewards.save(rule);
        return rewardMap(saved);
    }

    @DeleteMapping("/rewards/{id}")
    public Map<String, Object> deleteReward(@PathVariable Long id) {
        current.requireAdmin();
        rewards.delete(rewards.findById(id).orElseThrow(() -> new IllegalArgumentException("reward_not_found")));
        return Map.of("ok", true);
    }

    private void validateReward(ArenaReward rule) {
        if (!Set.of("level", "rank", "badge").contains(rule.getRuleType())) {
            throw new IllegalArgumentException("reward_rule_type_invalid");
        }
        if (!Set.of("none", "license", "discount_percent", "discount_amount").contains(rule.getGrantType())) {
            throw new IllegalArgumentException("reward_grant_type_invalid");
        }
        if ("level".equals(rule.getRuleType())) {
            try {
                if (Integer.parseInt(rule.getRuleKey()) < 2) throw new NumberFormatException();
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("invalid_reward_level");
            }
        } else if ("rank".equals(rule.getRuleType())) {
            try {
                int rank = Integer.parseInt(rule.getRuleKey());
                if (rank < 2 || rank > 7) throw new NumberFormatException();
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("invalid_reward_rank");
            }
        }
        if ("license".equals(rule.getGrantType()) && rule.getProductId() == null) {
            throw new IllegalArgumentException("reward_product_required");
        }
        if ("discount_percent".equals(rule.getGrantType())
                && (rule.getPercentOff() == null || rule.getPercentOff() < 1 || rule.getPercentOff() > 100)) {
            throw new IllegalArgumentException("reward_percent_invalid");
        }
        if ("discount_amount".equals(rule.getGrantType())
                && (rule.getAmountOff() == null || rule.getAmountOff() < 1)) {
            throw new IllegalArgumentException("reward_amount_invalid");
        }
    }

    private Map<String, Object> rewardMap(ArenaReward rule) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rule.getExternalId());
        m.put("database_id", rule.getId());
        m.put("rule_type", rule.getRuleType());
        m.put("rule_key", rule.getRuleKey());
        m.put("title", rule.getTitle());
        m.put("grant_type", rule.getGrantType());
        m.put("product_id", rule.getProductId());
        m.put("duration_days", rule.getDurationDays());
        m.put("seat_quantity", rule.getSeatQuantity());
        m.put("features_json", rule.getFeaturesJson());
        m.put("percent_off", rule.getPercentOff());
        m.put("amount_off", rule.getAmountOff());
        m.put("code_valid_days", rule.getCodeValidDays());
        m.put("active", rule.isActive());
        m.put("created_at", rule.getCreatedAt() == null ? null : rule.getCreatedAt().toString());
        return m;
    }

    // ------------------------------------------------------------------
    // Tasks
    // ------------------------------------------------------------------

    @GetMapping("/tasks")
    public Map<String, Object> listTasks() {
        current.requireAdmin();
        List<Map<String, Object>> items = new ArrayList<>();
        for (TaskDef task : tasks.findAllByOrderBySortOrderAscIdAsc()) items.add(taskMap(task));
        return Map.of("items", items, "total", items.size());
    }

    @PostMapping("/tasks")
    public Map<String, Object> createTask(@RequestBody Map<String, Object> body) {
        current.requireAdmin();
        String key = text(body.get("task_key"));
        if (key == null || !key.matches("[a-z0-9_-]{2,64}")) throw new IllegalArgumentException("task_key_invalid");
        if (tasks.findByTaskKey(key).isPresent()) throw new IllegalArgumentException("task_exists");
        TaskDef saved = tasks.save(parseTask(TaskDef.builder().taskKey(key), body));
        return taskMap(saved);
    }

    @PutMapping("/tasks/{id}")
    public Map<String, Object> updateTask(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        current.requireAdmin();
        TaskDef task = tasks.findById(id).orElseThrow(() -> new IllegalArgumentException("task_not_found"));
        TaskDef updated = parseTask(TaskDef.builder().taskKey(task.getTaskKey()), body);
        task.setTitle(updated.getTitle());
        task.setDescription(updated.getDescription());
        task.setTaskType(updated.getTaskType());
        task.setEventKey(updated.getEventKey());
        task.setTargetCount(updated.getTargetCount());
        task.setXpReward(updated.getXpReward());
        task.setRpReward(updated.getRpReward());
        task.setSortOrder(updated.getSortOrder());
        task.setActive(updated.isActive());
        return taskMap(tasks.save(task));
    }

    @DeleteMapping("/tasks/{id}")
    public Map<String, Object> deleteTask(@PathVariable Long id) {
        current.requireAdmin();
        tasks.delete(tasks.findById(id).orElseThrow(() -> new IllegalArgumentException("task_not_found")));
        return Map.of("ok", true);
    }

    private TaskDef parseTask(TaskDef.TaskDefBuilder builder, Map<String, Object> body) {
        String type = orDefault(text(body.get("task_type")), "daily");
        if (!Set.of("one_time", "daily", "weekly", "monthly").contains(type)) {
            throw new IllegalArgumentException("task_type_invalid");
        }
        String eventKey = orDefault(text(body.get("event_key")), "login");
        if (!Set.of("login", "thread", "reply", "comment", "review", "purchase", "usage_minutes", "like_received", "referral").contains(eventKey)) {
            throw new IllegalArgumentException("task_event_invalid");
        }
        return builder
                .title(requiredText(body.get("title"), 140))
                .description(text(body.get("description")))
                .taskType(type)
                .eventKey(eventKey)
                .targetCount(Math.max(1, intValue(body.get("target_count"), 1)))
                .xpReward(Math.max(0, intValue(body.get("xp_reward"), 0)))
                .rpReward(Math.max(0, intValue(body.get("rp_reward"), 0)))
                .sortOrder(intValue(body.get("sort_order"), 100))
                .active(boolValue(body.get("active"), true))
                .build();
    }

    private Map<String, Object> taskMap(TaskDef task) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", task.getId());
        m.put("task_key", task.getTaskKey());
        m.put("title", task.getTitle());
        m.put("description", task.getDescription());
        m.put("task_type", task.getTaskType());
        m.put("event_key", task.getEventKey());
        m.put("target_count", task.getTargetCount());
        m.put("xp_reward", task.getXpReward());
        m.put("rp_reward", task.getRpReward());
        m.put("sort_order", task.getSortOrder());
        m.put("active", task.isActive());
        return m;
    }

    // ------------------------------------------------------------------
    // Engine settings (curve, ranks, XP values, bad-sport rules, invites)
    // ------------------------------------------------------------------

    /** Level-curve guide: XP needed per level and how the difficulty grows. */
    @GetMapping("/level-guide")
    public Map<String, Object> levelGuide() {
        current.requireAdmin();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("levels", arena.levelGuide());
        m.put("base", settings.getLong("arena.level_base", 45L));
        m.put("exponent", settings.getLong("arena.level_exponent", 118L));
        m.put("rank_ladder", arena.rankLadder(Long.MAX_VALUE));
        m.put("xp_sources", Map.of(
                "purchase", settings.getLong("xp.purchase", 150L),
                "thread", settings.getLong("xp.thread", 40L),
                "reply", settings.getLong("xp.reply", 15L),
                "comment", settings.getLong("xp.comment", 15L),
                "review", settings.getLong("xp.review", 20L),
                "comment_like", settings.getLong("xp.comment_like", 6L),
                "referral", settings.getLong("xp.referral", 200L)));
        return m;
    }

    // ------------------------------------------------------------------
    // Easter-egg hunt (code hunter)
    // ------------------------------------------------------------------

    @GetMapping("/easter-egg")
    public Map<String, Object> easterEggConfig() {
        current.requireAdmin();
        return arena.easterEggConfig();
    }

    @PutMapping("/easter-egg")
    public Map<String, Object> updateEasterEggConfig(@RequestBody Map<String, Object> body) {
        long adminId = current.requireAdmin().getUserId();
        arena.updateEasterEggConfig(body, adminId);
        return arena.easterEggConfig();
    }

    // ------------------------------------------------------------------
    // Bad-sport policy for staff accounts (owner only)
    // ------------------------------------------------------------------

    @GetMapping("/badsport-policy")
    public Map<String, Object> badSportPolicy() {
        current.requireOwner();
        return arena.badSportPolicyConfig();
    }

    @PutMapping("/badsport-policy")
    public Map<String, Object> updateBadSportPolicy(@RequestBody Map<String, Object> body) {
        long ownerId = current.requireOwner().getUserId();
        arena.updateBadSportPolicyConfig(body, ownerId);
        return arena.badSportPolicyConfig();
    }

    @GetMapping("/settings")
    public Map<String, Object> getSettings() {
        current.requireAdmin();
        Map<String, Object> m = new LinkedHashMap<>();
        Map<String, Long> numeric = new LinkedHashMap<>(settings.allNumeric());
        m.put("numeric", numeric);
        m.put("text", settings.allText());
        m.put("community", arena.communitySettings());
        m.put("rank_ladder", arena.rankLadder(Long.MAX_VALUE));
        m.put("unlock_catalog", Map.of(
                "banners", ArenaService.BANNERS,
                "characters", ArenaService.CHARACTERS,
                "frames", ArenaService.FRAMES));
        return m;
    }

    @PutMapping("/settings")
    public Map<String, Object> updateSettings(@RequestBody Map<String, Object> body) {
        long adminId = current.requireAdmin().getUserId();
        Object numericRaw = body.get("numeric");
        if (numericRaw instanceof Map<?, ?> numeric) {
            for (Map.Entry<?, ?> entry : numeric.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if (!SettingsService.NUMERIC_DEFAULTS.containsKey(key)) continue;
                try {
                    settings.setLong(key, Math.max(0, Long.parseLong(String.valueOf(entry.getValue()))), adminId);
                } catch (NumberFormatException ignored) { }
            }
        }
        Object communityRaw = body.get("community");
        if (communityRaw instanceof Map<?, ?> community) {
            Map<String, Long> values = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : community.entrySet()) {
                try { values.put(String.valueOf(entry.getKey()), Long.parseLong(String.valueOf(entry.getValue()))); }
                catch (NumberFormatException ignored) { }
            }
            arena.updateCommunitySettings(values, adminId);
        }
        Object textRaw = body.get("text");
        if (textRaw instanceof Map<?, ?> text) {
            for (Map.Entry<?, ?> entry : text.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if (!SettingsService.TEXT_DEFAULTS.containsKey(key)) continue;
                settings.setText(key, String.valueOf(entry.getValue()), adminId);
            }
        }
        return getSettings();
    }

    // ------------------------------------------------------------------
    // Bad sport: word list + incident history
    // ------------------------------------------------------------------

    @GetMapping("/words")
    public Map<String, Object> listWords() {
        current.requireAdmin();
        List<Map<String, Object>> items = new ArrayList<>();
        for (ModerationWord word : words.findAll()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", word.getId());
            m.put("word", word.getWord());
            m.put("active", word.isActive());
            items.add(m);
        }
        return Map.of("items", items);
    }

    @PostMapping("/words")
    public Map<String, Object> addWord(@RequestBody Map<String, Object> body) {
        current.requireAdmin();
        String word = text(body.get("word"));
        if (word == null || word.length() < 2 || word.length() > 80) throw new IllegalArgumentException("word_invalid");
        if (words.existsByWord(word)) throw new IllegalArgumentException("word_exists");
        ModerationWord saved = words.save(ModerationWord.builder().word(word).active(true).build());
        return Map.of("id", saved.getId(), "word", saved.getWord(), "active", saved.isActive());
    }

    @DeleteMapping("/words/{id}")
    public Map<String, Object> deleteWord(@PathVariable Long id) {
        current.requireAdmin();
        words.delete(words.findById(id).orElseThrow(() -> new IllegalArgumentException("word_not_found")));
        return Map.of("ok", true);
    }

    @GetMapping("/incidents")
    public Map<String, Object> incidents(@RequestParam(required = false, defaultValue = "0") Integer page,
                                         @RequestParam(required = false, defaultValue = "20") Integer size) {
        current.requireAdmin();
        Page<BadSportIncident> result = incidents.findAllByOrderByCreatedAtDesc(
                PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50))));
        List<Map<String, Object>> items = result.getContent().stream().map(incident -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", incident.getId());
            m.put("user_id", incident.getUserId());
            m.put("source", incident.getSource());
            m.put("reason", incident.getReason());
            m.put("action", incident.getAction());
            m.put("expires_at", incident.getExpiresAt() == null ? null : incident.getExpiresAt().toString());
            m.put("created_by_admin_id", incident.getCreatedByAdminId());
            m.put("created_at", incident.getCreatedAt() == null ? null : incident.getCreatedAt().toString());
            return m;
        }).toList();
        Map<String, Object> result2 = new LinkedHashMap<>();
        result2.put("items", items);
        result2.put("total", result.getTotalElements());
        return result2;
    }

    // ------------------------------------------------------------------
    // Referral / invite settings
    // ------------------------------------------------------------------

    @GetMapping("/referral-settings")
    public Map<String, Object> referralSettings() {
        current.requireAdmin();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(ReferralService.DISCOUNT_AMOUNT, referrals.settingLong(ReferralService.DISCOUNT_AMOUNT, 100_000L));
        m.put(ReferralService.XP_EVERY, referrals.settingLong(ReferralService.XP_EVERY, 3L));
        m.put(ReferralService.XP_REWARD, referrals.settingLong(ReferralService.XP_REWARD, 150L));
        m.put("referral.min_order_amount", settings.getLong("referral.min_order_amount", 0L));
        m.put("referral.share_message", settings.getText("referral.share_message"));
        return m;
    }

    @PutMapping("/referral-settings")
    public Map<String, Object> updateReferralSettings(@RequestBody Map<String, Object> body) {
        long adminId = current.requireAdmin().getUserId();
        applyLong(body, ReferralService.DISCOUNT_AMOUNT, v -> referrals.setSetting(ReferralService.DISCOUNT_AMOUNT, v, adminId));
        applyLong(body, ReferralService.XP_EVERY, v -> referrals.setSetting(ReferralService.XP_EVERY, v, adminId));
        applyLong(body, ReferralService.XP_REWARD, v -> referrals.setSetting(ReferralService.XP_REWARD, v, adminId));
        applyLong(body, "referral.min_order_amount", v -> settings.setLong("referral.min_order_amount", v, adminId));
        if (body.containsKey("referral.share_message")) {
            settings.setText("referral.share_message", String.valueOf(body.get("referral.share_message")), adminId);
        }
        return referralSettings();
    }

    private static void applyLong(Map<String, Object> body, String key, java.util.function.LongConsumer setter) {
        if (!body.containsKey(key)) return;
        try { setter.accept(Math.max(0, Long.parseLong(String.valueOf(body.get(key))))); }
        catch (NumberFormatException ignored) { }
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static String text(Object value) {
        if (value == null) return null;
        String result = String.valueOf(value).trim();
        return result.isEmpty() ? null : result;
    }

    private static String requiredText(Object value, int maxLength) {
        String result = text(value);
        if (result == null) throw new IllegalArgumentException("field_required");
        return result.length() <= maxLength ? result : result.substring(0, maxLength);
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static Integer intValue(Object value) {
        if (value == null) return null;
        try { return Integer.parseInt(String.valueOf(value).trim()); } catch (NumberFormatException e) { return null; }
    }

    private static int intValue(Object value, int fallback) {
        Integer result = intValue(value);
        return result == null ? fallback : result;
    }

    private static Long longValue(Object value) {
        if (value == null) return null;
        try { return Long.parseLong(String.valueOf(value).trim()); } catch (NumberFormatException e) { return null; }
    }

    private static boolean boolValue(Object value, boolean fallback) {
        if (value == null) return fallback;
        return Boolean.parseBoolean(String.valueOf(value));
    }
}
