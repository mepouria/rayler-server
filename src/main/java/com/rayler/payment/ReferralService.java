package com.rayler.payment;

import com.rayler.domain.payment.DiscountCode;
import com.rayler.domain.payment.DiscountCodeRepository;
import com.rayler.domain.payment.Order;
import com.rayler.domain.user.ReferralConversion;
import com.rayler.domain.user.ReferralConversionRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.settings.SiteSetting;
import com.rayler.settings.SiteSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;

@Service
public class ReferralService {
    public static final String DISCOUNT_AMOUNT = "referral.discount_amount";
    public static final String XP_EVERY = "referral.xp_every_qualified";
    public static final String XP_REWARD = "referral.xp_reward";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final UserRepository users;
    private final ReferralConversionRepository conversions;
    private final DiscountCodeRepository discounts;
    private final SiteSettingRepository settings;
    private final com.rayler.gamification.ArenaService arena;

    public ReferralService(UserRepository users, ReferralConversionRepository conversions,
                           DiscountCodeRepository discounts, SiteSettingRepository settings,
                           com.rayler.gamification.ArenaService arena) {
        this.users = users;
        this.conversions = conversions;
        this.discounts = discounts;
        this.settings = settings;
        this.arena = arena;
    }

    /** Invoked within the payment transaction; unique referral conversion makes this idempotent. */
    @Transactional
    public void onPaidOrder(Order order) {
        if (order == null || order.getAccountId() == null || order.getId() == null) return;
        User invited = users.findByIdForUpdate(order.getAccountId()).orElse(null);
        if (invited == null || invited.getReferredByUserId() == null) return;
        Long referrerId = invited.getReferredByUserId();
        if (referrerId.equals(invited.getUserId())) return;
        if (conversions.existsByReferredUserId(invited.getUserId())) return;
        // Lock the inviter as well: multiple invitees can pay at the same time,
        // but referral milestone counting and XP grants must remain sequential.
        User referrer = users.findByIdForUpdate(referrerId).orElse(null);
        if (referrer == null || conversions.existsByReferredUserId(invited.getUserId())) return;

        long amount = Math.max(0L, settingLong(DISCOUNT_AMOUNT, 100_000L));
        String code = amount > 0 ? createRewardCoupon(referrerId, amount) : null;
        int every = (int) Math.max(1, Math.min(100, settingLong(XP_EVERY, 3L)));
        long xp = Math.max(0L, Math.min(10_000L, settingLong(XP_REWARD, 150L)));
        long currentQualified = conversions.countByReferrerUserId(referrerId) + 1;
        long xpGranted = currentQualified % every == 0 ? xp : 0L;

        ReferralConversion conversion = conversions.save(ReferralConversion.builder()
                .referrerUserId(referrerId)
                .referredUserId(invited.getUserId())
                .firstPaidOrderId(order.getId())
                .rewardCode(code)
                .discountAmount(amount)
                .xpGranted(xpGranted)
                .build());
        // Arena XP/RP for the inviter (idempotent per conversion).
        try {
            arena.onReferralQualified(referrerId, conversion.getId());
        } catch (RuntimeException ignored) {
        }
    }

    public long settingLong(String key, long fallback) {
        String value = settings.findBySettingKey(key).map(SiteSetting::getSettingValue).orElse(null);
        if (value == null || value.isBlank()) return fallback;
        try { return Long.parseLong(value); } catch (NumberFormatException ignored) { return fallback; }
    }

    public void setSetting(String key, long value, Long adminId) {
        SiteSetting row = settings.findBySettingKey(key).orElseGet(() -> SiteSetting.builder().settingKey(key).build());
        row.setSettingValue(Long.toString(value));
        row.setUpdatedByAdminId(adminId);
        settings.save(row);
    }

    private String createRewardCoupon(Long referrerId, long amount) {
        String code = newCode();
        discounts.save(DiscountCode.builder()
                .code(code).amountOff(amount).currency("IRR")
                .maxUses(1).usedCount(0)
                .expiresAt(Instant.now().plusSeconds(180L * 86400L))
                .active(true).createdByAdmin("RAYLER_REFERRAL")
                .note("Referral reward for first paid invite")
                .allowedUserIds(String.valueOf(referrerId))
                .allowedPhones("").allowedProductCodes("")
                .build());
        return code;
    }

    private String newCode() {
        for (int attempt = 0; attempt < 40; attempt++) {
            StringBuilder value = new StringBuilder("INV-");
            for (int i = 0; i < 8; i++) value.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            if (!discounts.existsByCodeIgnoreCase(value.toString())) return value.toString();
        }
        throw new IllegalStateException("referral_reward_code_generation_failed");
    }
}
