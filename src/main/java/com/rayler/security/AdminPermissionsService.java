package com.rayler.security;

import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

/**
 * Granular admin permissions (owner-managed) with role defaults.
 *
 * Each admin section can be granted at three levels:
 *   - "none"  : no access at all
 *   - "read"  : can view data (GET/HEAD)
 *   - "write" : can view + create/modify/delete
 *
 * Role model:
 *   - Owner: bypasses everything (god mode).
 *   - Superadmin: starts from SUPERADMIN_DEFAULT (a mix of read/write) but
 *     the owner can reshape it per section at any time.
 *   - Regular admin: starts from ADMIN_DEFAULT (read everywhere + write on
 *     support/community/news/learning) and can be granted near-superadmin
 *     access per section while staying a regular admin.
 */
@Service
public class AdminPermissionsService {

    /** Admin panel sections in menu order. */
    public static final LinkedHashMap<String, String> SECTIONS = new LinkedHashMap<>();
    static {
        SECTIONS.put("overview", "داشبورد · Dashboard");
        SECTIONS.put("products", "محصولات و انتشارها · Products");
        SECTIONS.put("launcher", "انتشارهای لانچر · Launcher releases");
        SECTIONS.put("categories", "بازی‌ها و دسته‌بندی‌ها · Games");
        SECTIONS.put("plans", "پلن‌ها و قیمت‌ها · Plans");
        SECTIONS.put("licenses", "لایسنس‌ها · Licenses");
        SECTIONS.put("orders", "سفارش‌ها و پرداخت‌ها · Orders");
        SECTIONS.put("discounts", "کدهای تخفیف و کمپین‌ها · Discounts");
        SECTIONS.put("gamification", "گیمیفیکیشن و جوایز · Gamification");
        SECTIONS.put("accounts", "حساب‌های کاربری · Accounts");
        SECTIONS.put("reviews", "نظرات محصولات · Reviews");
        SECTIONS.put("community", "کامیونیتی · Community");
        SECTIONS.put("news", "Intel · Intel publishing");
        SECTIONS.put("learning", "صفحات آموزشی · Learning pages");
        SECTIONS.put("notifications", "اعلانات · Notifications");
        SECTIONS.put("media", "مدیا و استوریج · Media & Storage");
        SECTIONS.put("ads", "تبلیغات · Advertisements");
        SECTIONS.put("wallet", "کیف پول · Wallet");
        SECTIONS.put("support", "تیکت‌ها و چت · Support");
        SECTIONS.put("audit", "گزارش فعالیت‌ها · Audit logs");
        SECTIONS.put("settings", "تنظیمات سایت · Settings");
    }

    public static final Set<String> LEVELS = Set.of("none", "read", "write");

    /** What a superadmin gets the moment they are promoted (owner can override). */
    public static final Map<String, String> SUPERADMIN_DEFAULT = Map.ofEntries(
            Map.entry("overview", "write"),
            Map.entry("products", "write"),
            Map.entry("launcher", "write"),
            Map.entry("categories", "write"),
            Map.entry("plans", "read"),
            Map.entry("licenses", "write"),
            Map.entry("orders", "write"),
            Map.entry("discounts", "write"),
            Map.entry("gamification", "read"),
            Map.entry("accounts", "read"),
            Map.entry("reviews", "write"),
            Map.entry("community", "write"),
            Map.entry("news", "write"),
            Map.entry("learning", "write"),
            Map.entry("notifications", "write"),
            Map.entry("media", "write"),
            Map.entry("ads", "write"),
            Map.entry("wallet", "read"),
            Map.entry("support", "write"),
            Map.entry("audit", "read"),
            Map.entry("settings", "read")
    );

    /** What a regular admin gets by default: read everywhere, write on content/support. */
    public static final Map<String, String> ADMIN_DEFAULT = Map.ofEntries(
            Map.entry("overview", "read"),
            Map.entry("products", "read"),
            Map.entry("launcher", "read"),
            Map.entry("categories", "read"),
            Map.entry("plans", "read"),
            Map.entry("licenses", "read"),
            Map.entry("orders", "read"),
            Map.entry("discounts", "read"),
            Map.entry("gamification", "read"),
            Map.entry("accounts", "read"),
            Map.entry("reviews", "read"),
            Map.entry("community", "write"),
            Map.entry("news", "write"),
            Map.entry("learning", "write"),
            Map.entry("notifications", "read"),
            Map.entry("media", "read"),
            Map.entry("ads", "read"),
            Map.entry("wallet", "none"),
            Map.entry("support", "write"),
            Map.entry("audit", "none"),
            Map.entry("settings", "none")
    );

    private final UserRepository users;
    private final JsonMapper mapper = new JsonMapper();

    public AdminPermissionsService(UserRepository users) {
        this.users = users;
    }

    /** Map a /v1/admin/** request path to its permission section. */
    public static String sectionForPath(String path) {
        if (path == null) return null;
        String p = path.startsWith("/v1/admin/") ? path.substring("/v1/admin/".length()) : path;
        String head = (p.contains("/") ? p.substring(0, p.indexOf('/')) : p).trim();
        if (head.isEmpty()) return "overview";
        return switch (head) {
            case "stats", "insights", "presence" -> "overview";
            case "products" -> "products";
            case "launcher" -> "launcher";
            case "categories" -> "categories";
            case "plans" -> "plans";
            case "licenses" -> "licenses";
            case "orders" -> "orders";
            case "discounts", "product-discounts" -> "discounts";
            case "gamification" -> "gamification";
            case "accounts" -> "accounts";
            case "reviews" -> "reviews";
            case "community" -> "community";
            case "news" -> "news";
            case "tutorials", "learning" -> "learning";
            case "notifications" -> "notifications";
            case "media", "media-assets" -> "media";
            case "ads" -> "ads";
            case "wallet" -> "wallet";
            case "system" -> "settings"; // owner-only tools live under system, gated by requireOwner
            case "support" -> "support";
            case "audit" -> "audit";
            case "settings" -> "settings";
            case "admin-permissions" -> "admin-permissions";
            default -> null; // unknown admin path -> role checks only
        };
    }

    /** Effective permission map for a user (owner = everything writable). */
    public Map<String, String> effectivePermissions(User user) {
        Map<String, String> result = new LinkedHashMap<>();
        if (user == null) {
            SECTIONS.keySet().forEach(k -> result.put(k, "none"));
            return result;
        }
        if (user.isOwner()) {
            SECTIONS.keySet().forEach(k -> result.put(k, "write"));
            return result;
        }
        if (!user.isAdmin() && !user.isSuperAdmin()) {
            SECTIONS.keySet().forEach(k -> result.put(k, "none"));
            return result;
        }
        Map<String, String> stored = parseStored(user.getAdminPermissionsJson());
        Map<String, String> defaults = user.isSuperAdmin() ? SUPERADMIN_DEFAULT : ADMIN_DEFAULT;
        for (String section : SECTIONS.keySet()) {
            result.put(section, stored != null ? stored.getOrDefault(section, "none") : defaults.getOrDefault(section, "read"));
        }
        return result;
    }

    /** Whether the user may perform the operation on the section. */
    public boolean hasAccess(User user, String section, boolean write) {
        if (user == null || section == null) return false;
        if (user.isOwner()) return true;
        if (!user.isAdmin() && !user.isSuperAdmin()) return false;
        if (!"active".equals(user.getStatus())) return false;
        Map<String, String> stored = parseStored(user.getAdminPermissionsJson());
        Map<String, String> defaults = user.isSuperAdmin() ? SUPERADMIN_DEFAULT : ADMIN_DEFAULT;
        String level = stored != null ? stored.getOrDefault(section, "none") : defaults.getOrDefault(section, "none");
        return "write".equals(level) || (!write && "read".equals(level));
    }

    public Map<String, String> parseStored(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            Map<String, Object> raw = mapper.readValue(json, Map.class);
            Map<String, String> result = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : raw.entrySet()) {
                if (SECTIONS.containsKey(entry.getKey()) && LEVELS.contains(String.valueOf(entry.getValue()))) {
                    result.put(entry.getKey(), String.valueOf(entry.getValue()));
                }
            }
            return result;
        } catch (Exception invalid) {
            return null;
        }
    }

    @Transactional
    public Map<String, Object> setPermissions(Long targetUserId, Map<String, Object> body) {
        User target = users.findById(targetUserId).orElseThrow(() -> new NotFoundException("user_not_found"));
        if (target.isOwner()) throw new NotFoundException("user_not_found");
        if (!target.isAdmin() && !target.isSuperAdmin()) throw new IllegalArgumentException("target_not_admin");
        Map<String, String> clean = new LinkedHashMap<>();
        for (String section : SECTIONS.keySet()) {
            Object value = body.get(section);
            if (value != null && LEVELS.contains(String.valueOf(value))) clean.put(section, String.valueOf(value));
        }
        if (clean.isEmpty()) throw new IllegalArgumentException("permissions_map_empty");
        try {
            target.setAdminPermissionsJson(mapper.writeValueAsString(clean));
        } catch (Exception e) {
            throw new IllegalArgumentException("permissions_map_invalid");
        }
        users.save(target);
        return permissionsView(target);
    }

    @Transactional
    public Map<String, Object> clearPermissions(Long targetUserId) {
        User target = users.findById(targetUserId).orElseThrow(() -> new NotFoundException("user_not_found"));
        target.setAdminPermissionsJson(null);
        users.save(target);
        return permissionsView(target);
    }

    public Map<String, Object> permissionsView(User user) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("user_id", user.getExternalId());
        m.put("database_id", user.getUserId());
        m.put("username", user.getUsername());
        m.put("display_name", user.getDisplayName());
        m.put("avatar_url", user.getAvatarUrl());
        m.put("admin", user.isAdmin());
        m.put("superuser", user.isSuperAdmin());
        m.put("owner", user.isOwner());
        m.put("custom", parseStored(user.getAdminPermissionsJson()) != null);
        m.put("permissions", effectivePermissions(user));
        return m;
    }

    /** All admins + superusers for the owner's permission manager UI. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> adminList() {
        List<User> rows = users.findAll().stream()
                .filter(u -> u.isAdmin() || u.isSuperAdmin() || u.isOwner())
                .sorted(Comparator
                        .comparing(User::isOwner, Comparator.reverseOrder())
                        .thenComparing(User::isSuperAdmin, Comparator.reverseOrder())
                        .thenComparing(u -> u.getCreatedAt() == null ? java.time.Instant.EPOCH : u.getCreatedAt()))
                .toList();
        return rows.stream().map(this::permissionsView).toList();
    }
}
