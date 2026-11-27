package com.rayler.gamification;

import com.rayler.domain.gamification.BadSportIncident;
import com.rayler.domain.gamification.BadSportIncidentRepository;
import com.rayler.domain.gamification.ModerationWord;
import com.rayler.domain.gamification.ModerationWordRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.notification.NotificationService;
import com.rayler.settings.SettingsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Rudeness / profanity detector feeding the bad-sport system.
 *
 * Escalation ladder (matches the product brief):
 *   strike 1 -> warning notification
 *   strike 2 -> 1 week bad-sport
 *   strike 3 -> 1 month bad-sport
 *   strike 4+ -> permanent bad-sport
 *
 * Detection is content-based only: comments/threads may still be approved by
 * moderators, but every match is recorded and the author is warned.
 */
@Service
public class ProfanityGuard {

    private final ModerationWordRepository words;
    private final BadSportIncidentRepository incidents;
    private final UserRepository users;
    private final NotificationService notifications;
    private final SettingsService settings;

    public ProfanityGuard(ModerationWordRepository words,
                          BadSportIncidentRepository incidents,
                          UserRepository users,
                          NotificationService notifications,
                          SettingsService settings) {
        this.words = words; this.incidents = incidents; this.users = users;
        this.notifications = notifications; this.settings = settings;
    }

    /** Check a piece of user-written content; records a strike when it matches. */
    @Transactional
    public boolean scan(Long userId, String content, String context) {
        if (userId == null || content == null || content.isBlank()) return false;
        String normalized = normalize(content);
        String matched = null;
        for (ModerationWord word : words.findAllByActiveTrue()) {
            String needle = normalize(word.getWord());
            if (!needle.isEmpty() && normalized.contains(needle)) {
                matched = word.getWord();
                break;
            }
        }
        if (matched == null) return false;
        recordIncident(userId, "auto", "کلمه نامناسب «" + matched + "» در " + context);
        return true;
    }

    /** Escalate the bad-sport ladder for this user.
     *
     *  Staff policy (owner-configurable): by default admins/superusers/owner
     *  are exempt from the automatic escalation. The owner can flip
     *  arena.badsport.admin_exempt off (automation applies to everyone) or
     *  explicitly include specific admin user-ids via
     *  arena.badsport.admin_included (CSV of database user ids).
     */
    @Transactional
    public void recordIncident(Long userId, String source, String reason) {
        User user = users.findById(userId).orElse(null);
        if (user == null) return;
        if (isStaffExempt(user)) return; // staff handled manually (unless owner opted in)

        int strikes = user.getBadSportStrikes() + 1;
        user.setBadSportStrikes(strikes);
        user.setBadSportReason(reason == null ? "رفتار نامناسب" : reason);

        String action;
        Instant expires = null;
        switch (strikes) {
            case 1 -> action = "warning";
            case 2 -> { action = "week"; user.setBadSport(true); expires = Instant.now().plus(Duration.ofDays(7)); }
            case 3 -> { action = "month"; user.setBadSport(true); expires = Instant.now().plus(Duration.ofDays(30)); }
            default -> { action = "permanent"; user.setBadSport(true); expires = null; }
        }
        user.setBadSportUntil(expires);
        users.save(user);

        incidents.save(BadSportIncident.builder()
                .userId(userId).source(source).reason(reason).action(action).expiresAt(expires)
                .createdAt(Instant.now())
                .build());

        String title = switch (action) {
            case "warning" -> "هشدار رفتاری";
            case "week" -> "محدودیت یک‌هفته‌ای";
            case "month" -> "محدودیت یک‌ماهه";
            default -> "محدودیت دائمی";
        };
        String body = switch (action) {
            case "warning" -> "زبان استفاده‌شده در پیام‌ت مناسب نیست. لطفا محترمانه صحبت کن تا محدودیتی برات ثبت نشه.";
            case "week" -> "به دلیل تکرار رفتار نامناسب، به مدت یک هفته امکان ارسال مطلب نداری.";
            case "month" -> "به دلیل تکرار رفتار نامناسب، به مدت یک ماه امکان ارسال مطلب نداری.";
            default -> "به دلیل تکرار رفتار نامناسب، محدودیت ارسال مطلب به صورت دائمی فعال شد.";
        };
        notifications.create(userId, "moderation", title, body, "/account/arena", null);
    }

    /**
     * Staff exemption: admins/owner are exempt while the owner-level switch is
     * on, EXCEPT accounts the owner explicitly listed in admin_included. The
     * owner account itself is never auto-escalated.
     */
    private boolean isStaffExempt(User user) {
        if (user.isOwner()) return true;
        boolean staff = user.isAdmin() || user.isSuperAdmin();
        if (!staff) return false;
        if (Math.max(0, settings.getLong("arena.badsport.admin_exempt", 1L)) != 1L) return false;
        return !includedAdminIds().contains(user.getUserId());
    }

    private java.util.Set<Long> includedAdminIds() {
        String csv = settings.getText("arena.badsport.admin_included");
        if (csv == null || csv.isBlank()) return java.util.Set.of();
        java.util.Set<Long> ids = new java.util.HashSet<>();
        for (String part : csv.split(",")) {
            try { ids.add(Long.parseLong(part.trim())); } catch (Exception ignored) { }
        }
        return ids;
    }

    /** Admin manual set/clear of the bad-sport flag. */
    @Transactional
    public void setManually(Long userId, boolean on, String reason, Integer days, Long adminId) {
        User user = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        if (on) {
            user.setBadSport(true);
            user.setBadSportUntil(days == null || days <= 0 ? null : Instant.now().plus(Duration.ofDays(days)));
            if (reason != null && !reason.isBlank()) user.setBadSportReason(reason.trim());
            incidents.save(BadSportIncident.builder()
                    .userId(userId).source("manual").reason(reason).action(days == null ? "permanent" : (days > 30 ? "month" : "week"))
                    .expiresAt(user.getBadSportUntil()).createdByAdminId(adminId).createdAt(Instant.now())
                    .build());
            notifications.create(userId, "moderation",
                    user.getBadSportUntil() == null ? "محدودیت دائمی" : "محدودیت موقت",
                    "یک مدیر محدودیت Bad Sport را برای حساب تو فعال کرد.",
                    "/account/arena", null);
        } else {
            user.setBadSport(false);
            user.setBadSportUntil(null);
            user.setBadSportStrikes(0);
            user.setBadSportReason(null);
            incidents.save(BadSportIncident.builder()
                    .userId(userId).source("manual").reason(reason).action("removed")
                    .createdByAdminId(adminId).createdAt(Instant.now())
                    .build());
        }
        users.save(user);
    }

    private static String normalize(String value) {
        // Arabic Yeh/Kaf -> Persian, strip zero-width joiners, lowercase.
        return value.replace('\u064A', '\u06CC').replace('\u0643', '\u06A9')
                .replace("\u200C", "").replace("\u200D", "")
                .trim().toLowerCase(Locale.ROOT);
    }

    /** Seed the word list once (admin can extend it later from the panel). */
    @Transactional
    public void seedDefaults() {
        // Deliberately conservative: only strong profanity roots that do not
        // appear as substrings of everyday words. The admin can extend the list.
        List<String> defaults = List.of(
                "کیر", "کص", "کس نن", "ننه کص", "جنده", "خارکص", "حرومزاده",
                "کثافت", "هرزه", "بی‌ادب", "احمق", "عوضی", "کون", "ساک"
        );
        for (String word : defaults) {
            String clean = word.trim();
            if (!clean.isEmpty() && !words.existsByWord(clean)) {
                words.save(ModerationWord.builder().word(clean).active(true).build());
            }
        }
    }
}
