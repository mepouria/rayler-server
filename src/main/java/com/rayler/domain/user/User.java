package com.rayler.domain.user;

import com.rayler.common.base.BaseEntity;
import com.rayler.common.base.ExternalIdListener;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "users")
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EntityListeners(ExternalIdListener.class)
public class User extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "users_seq")
    @SequenceGenerator(name = "users_seq", sequenceName = "users_seq", initialValue = 100, allocationSize = 50)
    private Long userId;

    @Column(name = "external_id", unique = true, length = 36)
    private String externalId;

    @Column(unique = true, length = 255)
    private String email;

    @Column(unique = true, length = 32)
    private String phone;

    @Column(unique = true, length = 32)
    private String username;

    @Column(name = "display_name", length = 80)
    private String displayName;

    @Column(name = "avatar_url", length = 512)
    private String avatarUrl;

    @Column(name = "bio", length = 500)
    private String bio;

    @Column(name = "location", length = 100)
    private String location;

    @Column(name = "website_url", length = 255)
    private String websiteUrl;

    @Column(name = "profile_visibility", nullable = false, length = 16)
    @Builder.Default
    private String profileVisibility = "public";

    /** Whether this user's community posts may be shown publicly on their profile. */
    @Column(name = "community_posts_public", nullable = false)
    @Builder.Default
    private boolean communityPostsPublic = false;

    /**
     * Bad-sport flag (GTA-style): restricted from creating community threads,
     * replying, commenting on Intel posts and writing product reviews.
     * Different from a ban - the account itself stays fully usable.
     */
    @Column(name = "bad_sport", nullable = false)
    @Builder.Default
    private boolean badSport = false;

    /** Optional admin note about why this user is flagged as bad sport. */
    @Column(name = "bad_sport_reason", length = 300)
    private String badSportReason;

    /** When the bad-sport restriction expires (null = permanent while badSport is on). */
    @Column(name = "bad_sport_until")
    private Instant badSportUntil;

    /** How many profanity strikes this account has accumulated (drives escalation). */
    @Column(name = "bad_sport_strikes", nullable = false)
    @Builder.Default
    private int badSportStrikes = 0;

    /** Blue verification tick - granted manually by admins only. */
    @Column(name = "verified", nullable = false)
    @Builder.Default
    private boolean verified = false;

    /** Developer tag - granted manually by admins only, no task behind it. */
    @Column(name = "developer_tag", nullable = false)
    @Builder.Default
    private boolean developerTag = false;

    /**
     * Publisher role: may publish Intel posts (after admin approval) and community
     * threads (3 per 24h) plus upload media (after approval). Gets no admin tools
     * and is displayed like a regular user.
     */
    @Column(name = "is_publisher", nullable = false)
    @Builder.Default
    private boolean publisher = false;

    /** Wallet balance in the smallest currency unit (Rial). Never negative. */
    @Column(name = "wallet_balance", nullable = false)
    @Builder.Default
    private long walletBalance = 0L;

    /** Selected profile banner key from the unlockable banner catalog (or "custom"). */
    @Column(name = "banner_key", length = 32)
    @Builder.Default
    private String bannerKey = "aurora";

    /** Custom uploaded banner (only honoured for high-level accounts). */
    @Column(name = "banner_url", length = 512)
    private String bannerUrl;

    /** Equipped animated companion character key (unlocked at high levels). */
    @Column(name = "character_key", length = 32)
    @Builder.Default
    private String characterKey = "";

    /** Equipped animated profile frame key (unlocked at high levels). */
    @Column(name = "frame_key", length = 32)
    @Builder.Default
    private String frameKey = "";

    /** Whether XP/level/badges/rank are shown publicly on this user's profile and posts. */
    @Column(name = "gamification_visible", nullable = false)
    @Builder.Default
    private boolean gamificationVisible = true;

    /**
     * Granular admin permissions as JSON: {"section":"read|write", ...}.
     * null/blank = full legacy access (owner/superuser always bypass).
     */
    @Column(name = "admin_permissions_json", columnDefinition = "TEXT")
    private String adminPermissionsJson;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(nullable = false, length = 16)
    @Builder.Default
    private String status = "active";

    /** Reason shown to a banned user on login attempts (null unless banned). */
    @Column(name = "ban_reason", length = 500)
    private String banReason;

    /** When the ban expires (null = permanent ban, only meaningful while status = banned). */
    @Column(name = "banned_until")
    private java.time.Instant bannedUntil;

    @Column(name = "is_admin", nullable = false)
    @Builder.Default
    private boolean admin = false;

    /** Superuser sits above admin and manages admin accounts & permissions. */
    @Column(name = "is_superuser", nullable = false)
    @Builder.Default
    private boolean superAdmin = false;

    /**
     * Owner: exactly one account, above superuser. Nobody may modify, suspend,
     * ban or demote the owner - god mode. Only the owner can transfer this flag.
     */
    @Column(name = "is_owner", nullable = false)
    @Builder.Default
    private boolean owner = false;

    /** Two-factor channel: none | email | phone. */
    @Column(name = "two_factor_channel", nullable = false, length = 16)
    @Builder.Default
    private String twoFactorChannel = "none";

    /** Per-account upload allowance in MiB. A null value uses the configured default. */
    @Column(name = "upload_limit_mb")
    @Builder.Default
    private Integer uploadLimitMb = 100;

    @Column(name = "email_notifications_enabled", nullable = false)
    @Builder.Default
    private boolean emailNotificationsEnabled = false;

    @Column(name = "sms_notifications_enabled", nullable = false)
    @Builder.Default
    private boolean smsNotificationsEnabled = false;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "phone_verified_at")
    private Instant phoneVerifiedAt;

    /** Badge identifiers the user has chosen to showcase publicly (maximum two). */
    @Column(name = "equipped_badges", columnDefinition = "TEXT")
    @Builder.Default
    private String equippedBadges = "";

    /** Public invite code. It is generated once and never changes. */
    @Column(name = "referral_code", unique = true, length = 16)
    private String referralCode;

    /**
     * Per-user profile self-customization: JSON map of section visibility
     * switches ({@code show_level, show_rank, show_badges, ...}). Missing
     * keys default to visible. See ProfileController.PREFERENCE_KEYS.
     */
    @Column(name = "profile_prefs_json", columnDefinition = "TEXT")
    private String profilePrefsJson;

    /** The user who invited this account; immutable after registration. */
    @Column(name = "referred_by_user_id")
    private Long referredByUserId;

    @PrePersist
    @PreUpdate
    public void ensureReferralCode() {
        if (referralCode == null || referralCode.isBlank()) {
            final String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
            java.security.SecureRandom random = new java.security.SecureRandom();
            StringBuilder code = new StringBuilder("RLY");
            for (int i = 0; i < 9; i++) code.append(alphabet.charAt(random.nextInt(alphabet.length())));
            referralCode = code.toString();
        }
    }
}
