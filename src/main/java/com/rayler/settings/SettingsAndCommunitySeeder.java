package com.rayler.settings;

import com.rayler.domain.community.CommunityCategoryRepository;
import com.rayler.domain.community.CommunityCategory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Fixes the dead community state: when no active category exists the composer is
 * permanently blocked with "هنوز دسته‌بندی فعالی وجود ندارد". This seeder creates
 * the default categories exactly once so the engine is never empty again.
 */
@Component
public class SettingsAndCommunitySeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SettingsAndCommunitySeeder.class);
    private static final List<Map<String, String>> DEFAULT_CATEGORIES = List.of(
            Map.of("slug", "announcements", "nameFa", "اعلانات", "nameEn", "Announcements",
                    "description", "اطلاعیه‌های رسمی تیم Rayler", "iconKey", "megaphone", "accentColor", "#7c5cff"),
            Map.of("slug", "general", "nameFa", "گفت‌وگوی عمومی", "nameEn", "General",
                    "description", "بحث آزاد درباره محصولات و بازی‌ها", "iconKey", "messages", "accentColor", "#22c55e"),
            Map.of("slug", "guides", "nameFa", "راهنما و آموزش", "nameEn", "Guides",
                    "description", "آموزش‌ها، ترفندها و راه‌اندازی محصولات", "iconKey", "book", "accentColor", "#0ea5e9"),
            Map.of("slug", "support", "nameFa", "پشتیبانی کاربران", "nameEn", "User Support",
                    "description", "پرسش و پاسخ بین کاربران", "iconKey", "lifebuoy", "accentColor", "#f59e0b"),
            Map.of("slug", "bug-reports", "nameFa", "گزارش باگ", "nameEn", "Bug Reports",
                    "description", "گزارش مشکلات فنی محصولات", "iconKey", "bug", "accentColor", "#ef4444"),
            Map.of("slug", "suggestions", "nameFa", "پیشنهادها", "nameEn", "Suggestions",
                    "description", "ایده‌های شما برای بهتر شدن Rayler", "iconKey", "lightbulb", "accentColor", "#ec4899")
    );

    private final SiteSettingRepository settings;
    private final CommunityCategoryRepository categories;

    public SettingsAndCommunitySeeder(SiteSettingRepository settings, CommunityCategoryRepository categories) {
        this.settings = settings;
        this.categories = categories;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        ensureDefaultSettings();
        seedCommunityCategories();
    }

    private void ensureDefaultSettings() {
        defaults().forEach((key, value) ->
                settings.findBySettingKey(key).orElseGet(() ->
                        settings.save(SiteSetting.builder().settingKey(key).settingValue(value).build())));
    }

    private void seedCommunityCategories() {
        if (categories.count() > 0) return;
        int order = 0;
        for (Map<String, String> row : DEFAULT_CATEGORIES) {
            categories.save(CommunityCategory.builder()
                    .slug(row.get("slug"))
                    .nameFa(row.get("nameFa"))
                    .nameEn(row.get("nameEn"))
                    .description(row.get("description"))
                    .iconKey(row.get("iconKey"))
                    .accentColor(row.get("accentColor"))
                    .sortOrder(order++)
                    .active(true)
                    .build());
        }
        log.info("Seeded {} default community categories", DEFAULT_CATEGORIES.size());
    }

    private static Map<String, String> defaults() {
        return Map.of(
                "reviews.require_approval", "true",
                "community.require_thread_approval", "true",
                "support.live_chat_enabled", "true"
        );
    }
}
