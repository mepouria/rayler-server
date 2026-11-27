package com.rayler.gamification;

import com.rayler.domain.gamification.BadgeDef;
import com.rayler.domain.gamification.BadgeDefRepository;
import com.rayler.domain.gamification.TaskDef;
import com.rayler.domain.gamification.TaskDefRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Seeds the default Arena catalog (12 secret badges + a mix of one-time and
 * looping tasks) on first boot. Everything stays editable from the admin panel.
 */
@Component
public class ArenaSeeder implements ApplicationRunner {

    private final BadgeDefRepository badges;
    private final TaskDefRepository tasks;
    private final ProfanityGuard profanity;

    public ArenaSeeder(BadgeDefRepository badges, TaskDefRepository tasks, ProfanityGuard profanity) {
        this.badges = badges; this.tasks = tasks; this.profanity = profanity;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedBadges();
        seedTasks();
        profanity.seedDefaults();
    }

    private void seedBadges() {
        if (badges.count() > 0) return;
        int order = 10;
        badges.save(BadgeDef.builder().badgeKey("first-purchase").title("اولین قدم")
                .description("اولین خریدت رو کامل کردی.").iconKey("rocket")
                .triggerKey("purchases").triggerThreshold(1).sortOrder(order += 10).build());
        badges.save(BadgeDef.builder().badgeKey("thread-starter").title("آغازگر")
                .description("اولین گفتگوت رو شروع کردی.").iconKey("message")
                .triggerKey("threads").triggerThreshold(1).sortOrder(order += 10).build());
        badges.save(BadgeDef.builder().badgeKey("community-pillar").title("ستون کامیونیتی")
                .description("۲۵ گفتگو شروع کردی؛ کامیونیتی روی شونه‌های شماست.").iconKey("pillar")
                .triggerKey("threads").triggerThreshold(25).sortOrder(order += 10).build());
        badges.save(BadgeDef.builder().badgeKey("helping-hand").title("دست یاری")
                .description("۵۰ پاسخ مفید ثبت کردی.").iconKey("hands")
                .triggerKey("replies").triggerThreshold(50).sortOrder(order += 10).build());
        badges.save(BadgeDef.builder().badgeKey("intel-voice").title("صدای Intel")
                .description("۱۰ دیدگاه تاییدشده در بخش Intel داری.").iconKey("intel")
                .triggerKey("intel_comments").triggerThreshold(10).sortOrder(order += 10).build());
        badges.save(BadgeDef.builder().badgeKey("critic").title("نقدگر")
                .description("۵ نقد صادقانه روی محصولات نوشتی.").iconKey("critic")
                .triggerKey("reviews").triggerThreshold(5).sortOrder(order += 10).build());
        badges.save(BadgeDef.builder().badgeKey("crowd-favorite").title("محبوب جمع")
                .description("محتوای‌ت ۱۰۰ لایک جمع کرد.").iconKey("heart")
                .triggerKey("likes_received").triggerThreshold(100).sortOrder(order += 10).build());
        badges.save(BadgeDef.builder().badgeKey("big-spender").title("حامی پروژه")
                .description("حمایت مالی قابل‌توجهی از Rayler کردی.").iconKey("wallet")
                .triggerKey("total_spent").triggerThreshold(10_000_000L).sortOrder(order += 10).build());
        badges.save(BadgeDef.builder().badgeKey("night-owl").title("شب‌زنده‌دار")
                .description("ساعت ۲ تا ۵ صبح هم آنلاین بودی؛ ۱۰ بار.").iconKey("owl")
                .triggerKey("night_activity").triggerThreshold(10).sortOrder(order += 10).build());
        badges.save(BadgeDef.builder().badgeKey("streak-7").title("هفته کامل")
                .description("۷ روز پشت‌سرهم وارد شدی.").iconKey("flame")
                .triggerKey("login_streak").triggerThreshold(7).sortOrder(order += 10).build());
        badges.save(BadgeDef.builder().badgeKey("loyal-member").title("عضو وفادار")
                .description("یک سال کامل کنار ما بودی.").iconKey("loyal")
                .triggerKey("account_age_days").triggerThreshold(365).sortOrder(order += 10).build());
        badges.save(BadgeDef.builder().badgeKey("code-hunter").title("شکارچی کد")
                .description("راز رو پیدا کردی. خودت می‌دونی چی رو.").iconKey("secret")
                .triggerKey("easter_egg").triggerThreshold(1).sortOrder(order += 10).build());
    }

    private void seedTasks() {
        if (tasks.count() > 0) return;
        int order = 10;
        tasks.save(TaskDef.builder().taskKey("daily-login").title("ورود روزانه")
                .description("هر روز یه سر به آرنا بزن.").taskType("daily")
                .eventKey("login").targetCount(1).xpReward(40).rpReward(25).sortOrder(order += 10).build());
        tasks.save(TaskDef.builder().taskKey("daily-voice").title("صدای امروز")
                .description("۳ دیدگاه تاییدشده در Intel ثبت کن.").taskType("daily")
                .eventKey("comment").targetCount(3).xpReward(60).rpReward(30).sortOrder(order += 10).build());
        tasks.save(TaskDef.builder().taskKey("daily-social").title("اجتماعی بودن")
                .description("۳ پاسخ در کامیونیتی بنویس.").taskType("daily")
                .eventKey("reply").targetCount(3).xpReward(45).rpReward(20).sortOrder(order += 10).build());
        tasks.save(TaskDef.builder().taskKey("weekly-shopper").title("خرید هفته")
                .description("این هفته یک خرید موفق ثبت کن.").taskType("weekly")
                .eventKey("purchase").targetCount(1).xpReward(150).rpReward(120).sortOrder(order += 10).build());
        tasks.save(TaskDef.builder().taskKey("weekly-usage").title("مارتن سنگین")
                .description("۵ ساعت از محصولات استفاده کن.").taskType("weekly")
                .eventKey("usage_minutes").targetCount(300).xpReward(200).rpReward(150).sortOrder(order += 10).build());
        tasks.save(TaskDef.builder().taskKey("weekly-star").title("محبوب هفته")
                .description("۱۰ لایک روی محتوای‌ت جمع کن.").taskType("weekly")
                .eventKey("like_received").targetCount(10).xpReward(120).rpReward(60).sortOrder(order += 10).build());
        tasks.save(TaskDef.builder().taskKey("monthly-hero").title("قهرمان ماه")
                .description("این ماه ۵ گفتگوی جدید شروع کن.").taskType("monthly")
                .eventKey("thread").targetCount(5).xpReward(300).rpReward(200).sortOrder(order += 10).build());
        tasks.save(TaskDef.builder().taskKey("first-purchase").title("اولین خرید")
                .description("اولین محصولت رو تهیه کن.").taskType("one_time")
                .eventKey("purchase").targetCount(1).xpReward(150).rpReward(100).sortOrder(order += 10).build());
        tasks.save(TaskDef.builder().taskKey("first-thread").title("اولین گفتگو")
                .description("اولین تاپیک کامیونیتی رو بساز.").taskType("one_time")
                .eventKey("thread").targetCount(1).xpReward(100).rpReward(60).sortOrder(order += 10).build());
        tasks.save(TaskDef.builder().taskKey("first-review").title("اولین نقد")
                .description("اولین نقد محصول رو بنویس.").taskType("one_time")
                .eventKey("review").targetCount(1).xpReward(100).rpReward(60).sortOrder(order += 10).build());
    }
}
