package com.rayler.admin;

import com.rayler.auth.service.AuthService;
import com.rayler.domain.license.License;
import com.rayler.domain.license.LicenseRepository;
import com.rayler.domain.product.Product;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.payment.Order;
import com.rayler.domain.payment.OrderItem;
import com.rayler.domain.payment.OrderItemRepository;
import com.rayler.domain.community.CommunityThread;
import com.rayler.domain.community.CommunityThreadRepository;
import com.rayler.domain.community.CommunityReplyRepository;
import com.rayler.domain.review.ProductReview;
import com.rayler.domain.review.ProductReviewRepository;
import com.rayler.domain.news.NewsPost;
import com.rayler.domain.news.NewsPostRepository;
import com.rayler.domain.news.NewsComment;
import com.rayler.domain.news.NewsCommentRepository;
import com.rayler.domain.payment.OrderRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.NotFoundException;
import com.rayler.security.CurrentUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.List;
import java.util.Map;

@Service
public class AdminAccountService {
    private final UserRepository users;
    private final LicenseRepository licenses;
    private final OrderRepository orders;
    private final AuthService authService;
    private final CurrentUser currentUser;
    private final ProductRepository products;
    private final OrderItemRepository orderItems;
    private final CommunityThreadRepository communityThreads;
    private final CommunityReplyRepository communityReplies;
    private final ProductReviewRepository reviews;
    private final NewsPostRepository newsPosts;
    private final NewsCommentRepository newsComments;
    private final com.rayler.gamification.ArenaService gamification;
    private final com.rayler.settings.SettingsService settings;

    public AdminAccountService(UserRepository users, LicenseRepository licenses, OrderRepository orders,
                               AuthService authService, CurrentUser currentUser, ProductRepository products,
                               OrderItemRepository orderItems, CommunityThreadRepository communityThreads,
                               CommunityReplyRepository communityReplies, ProductReviewRepository reviews,
                               NewsPostRepository newsPosts, NewsCommentRepository newsComments,
                               com.rayler.gamification.ArenaService gamification,
                               com.rayler.settings.SettingsService settings) {
        this.users = users;
        this.licenses = licenses;
        this.orders = orders;
        this.authService = authService;
        this.currentUser = currentUser;
        this.products = products;
        this.orderItems = orderItems;
        this.communityThreads = communityThreads;
        this.communityReplies = communityReplies;
        this.reviews = reviews;
        this.newsPosts = newsPosts;
        this.newsComments = newsComments;
        this.gamification = gamification;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public Map<String,Object> search(String query, String status, String role, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        int safeOffset = Math.max(0, offset);
        // Admins & superusers always float to the top so the owner can manage
        // their team first; everyone else is newest-first.
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt");
        if (role == null || role.isBlank() || "staff".equalsIgnoreCase(role)) sort = Sort.by(Sort.Direction.DESC, "createdAt");
        Page<User> page = users.searchAdminUsers(
                query == null || query.isBlank() ? null : query.trim(),
                status == null || status.isBlank() ? null : status.trim(),
                PageRequest.of(safeOffset / safeLimit, safeLimit, sort)
        );
        List<User> rows = new ArrayList<>(page.getContent());
        if (role != null && !role.isBlank()) {
            rows = rows.stream().filter(u -> matchesRole(u, role)).toList();
        }
        if (role == null || role.isBlank()) {
            rows = rows.stream().sorted(Comparator
                    .comparing(User::isOwner, Comparator.reverseOrder())
                    .thenComparing(User::isSuperAdmin, Comparator.reverseOrder())
                    .thenComparing(User::isAdmin, Comparator.reverseOrder())
                    .thenComparing(u -> u.getCreatedAt() == null ? java.time.Instant.EPOCH : u.getCreatedAt(), Comparator.reverseOrder()))
                    .toList();
        }
        Map<Long, Map<String,Object>> gam = gamification.profiles(rows.stream().map(User::getUserId).toList());
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("items", rows.stream().map(u -> summary(u, gam.get(u.getUserId()))).toList());
        result.put("total", page.getTotalElements());
        result.put("limit", safeLimit);
        result.put("offset", safeOffset);
        return result;
    }

    private static boolean matchesRole(User u, String role) {
        return switch (role.toLowerCase(Locale.ROOT)) {
            case "owner" -> u.isOwner();
            case "superuser" -> u.isSuperAdmin() && !u.isOwner();
            case "admin" -> u.isAdmin() && !u.isSuperAdmin() && !u.isOwner();
            case "staff" -> u.isAdmin() || u.isSuperAdmin() || u.isOwner();
            case "publisher" -> u.isPublisher();
            case "user" -> !u.isAdmin() && !u.isSuperAdmin() && !u.isOwner();
            default -> true;
        };
    }

    /** Toggle the bad-sport flag (community/comment restriction, not a ban). */
    @Transactional
    public Map<String,Object> setBadSport(String identifier, boolean enabled, String reason) {
        User actor = currentUser.requireAdmin();
        User target = resolve(identifier);
        currentUser.assertCanManage(actor, target);
        // Staff accounts are exempt by default. Only the owner may manually
        // include/exclude an administrator from Bad Sport enforcement.
        if ((target.isAdmin() || target.isSuperAdmin() || target.isOwner()) && !actor.isOwner()) {
            throw new ForbiddenException("badsport_staff_owner_only");
        }
        if (enabled) {
            target.setBadSport(true);
            target.setBadSportReason(reason == null ? null : reason.trim().isEmpty() ? null : reason.trim().intern());
        } else {
            target.setBadSport(false);
            target.setBadSportReason(null);
        }
        return summary(users.save(target), null);
    }

    /** Resolve an account identifier to the raw database id (for guards that need Long). */
    @Transactional(readOnly = true)
    public Long databaseIdOf(String identifier) {
        return resolve(identifier).getUserId();
    }

    /** Set a manual tag: verified (blue tick) | developer | publisher.
     *
     *  Permissions (2026-11):
     *   - The owner can grant/revoke verified + developer + publisher on any
     *     account, including their own.
     *   - Admins/superusers can only touch verified/developer when the owner
     *     has enabled the "admin.can_grant_verifications" switch; publisher
     *     stays manageable by regular admins.
     */
    @Transactional
    public Map<String,Object> setTag(String identifier, String tag, boolean on) {
        User actor = currentUser.requireAdmin();
        User target = resolve(identifier);
        currentUser.assertCanManage(actor, target);
        String cleanTag = tag == null ? "" : tag;
        if (("verified".equals(cleanTag) || "developer".equals(cleanTag))
                && !(actor.isOwner() || settings.getLong("admin.can_grant_verifications", 0L) == 1L)) {
            throw new ForbiddenException("verification_grant_owner_only");
        }
        switch (cleanTag) {
            case "verified" -> target.setVerified(on);
            case "developer" -> target.setDeveloperTag(on);
            case "publisher" -> target.setPublisher(on);
            default -> throw new IllegalArgumentException("unknown_tag");
        }
        return summary(users.save(target), null);
    }

    @Transactional(readOnly = true)
    public Map<String,Object> details(String identifier) {
        User user = resolve(identifier);
        Map<String,Object> result = summary(user, gamification.profile(user.getUserId()));
        result.put("license_count", licenses.countByOwnerUserId(user.getUserId()));
        result.put("order_count", orders.countByAccountId(user.getUserId()));
        result.put("paid_order_count", orders.countByAccountIdAndStatus(user.getUserId(), "paid"));
        result.put("email_verified", user.getEmailVerifiedAt() != null);
        result.put("phone_verified", user.getPhoneVerifiedAt() != null);
        result.put("upload_limit_mb", user.getUploadLimitMb() == null ? 100 : user.getUploadLimitMb());
        result.put("is_unlimited_upload", user.isOwner() || user.isSuperAdmin());

        List<Order> accountOrders = orders.findByAccountIdOrderByCreatedAtDesc(user.getUserId());
        Map<Long, Map<String, Object>> purchased = new LinkedHashMap<>();
        long paidTotal = 0;
        for (Order order : accountOrders) {
            if (!"paid".equalsIgnoreCase(order.getStatus())) continue;
            paidTotal += order.getTotalAmount();
            for (OrderItem item : orderItems.findByOrderId(order.getId())) {
                products.findById(item.getProductId()).ifPresent(product -> {
                    Map<String, Object> row = purchased.computeIfAbsent(product.getId(), ignored -> {
                        Map<String, Object> value = new LinkedHashMap<>();
                        value.put("code", product.getCode());
                        value.put("name", product.getDisplayName());
                        value.put("icon_url", product.getIconUrl());
                        value.put("quantity", 0);
                        return value;
                    });
                    row.put("quantity", ((Number) row.get("quantity")).intValue() + Math.max(1, item.getQuantity()));
                });
            }
        }
        result.put("paid_total_irr", paidTotal);
        result.put("purchased_products", new java.util.ArrayList<>(purchased.values()));

        List<Map<String, Object>> licenseRows = new java.util.ArrayList<>();
        for (License license : licenses.findByOwnerUserIdOrderByCreatedAtDesc(user.getUserId())) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", license.getExternalId());
            row.put("status", license.getStatus());
            row.put("source", license.getSource());
            row.put("expires_at", license.getExpiresAt() == null ? null : license.getExpiresAt().toString());
            row.put("product", products.findById(license.getProductId()).map(Product::getDisplayName).orElse("—"));
            row.put("key_prefix", license.getKeyPrefix());
            licenseRows.add(row);
        }
        result.put("licenses", licenseRows);

        result.put("community_topic_count", communityThreads.countByAuthorUserId(user.getUserId()));
        result.put("community_reply_count", communityReplies.countByAuthorUserIdAndStatus(user.getUserId(), "published")
                + communityReplies.countByAuthorUserIdAndStatus(user.getUserId(), "pending"));
        result.put("product_review_count", reviews.findByUserId(user.getUserId(), org.springframework.data.domain.PageRequest.of(0, 100)).getTotalElements());
        result.put("intel_post_count", newsPosts.findByAuthorUserIdOrderByCreatedAtDesc(user.getUserId(), org.springframework.data.domain.PageRequest.of(0, 100)).getTotalElements());
        result.put("intel_comment_count", newsComments.countByUserIdAndStatus(user.getUserId(), "approved")
                + newsComments.countByUserIdAndStatus(user.getUserId(), "pending")
                + newsComments.countByUserIdAndStatus(user.getUserId(), "rejected"));

        result.put("recent_community_topics", communityThreads.findByAuthorUserIdOrderByCreatedAtDesc(user.getUserId(), org.springframework.data.domain.PageRequest.of(0, 5))
                .getContent().stream().map(thread -> Map.of("id", thread.getExternalId(), "title", thread.getTitle(), "status", thread.getStatus(), "created_at", thread.getCreatedAt() == null ? "" : thread.getCreatedAt().toString())).toList());
        result.put("recent_product_reviews", reviews.findByUserId(user.getUserId(), org.springframework.data.domain.PageRequest.of(0, 5))
                .getContent().stream().map(review -> Map.of("id", review.getExternalId(), "title", review.getTitle() == null ? "" : review.getTitle(), "status", review.getStatus(), "created_at", review.getCreatedAt() == null ? "" : review.getCreatedAt().toString())).toList());
        result.put("recent_intel_posts", newsPosts.findByAuthorUserIdOrderByCreatedAtDesc(user.getUserId(), org.springframework.data.domain.PageRequest.of(0, 5))
                .getContent().stream().map(post -> Map.of("id", post.getId(), "title", post.getTitle(), "status", post.getStatus(), "created_at", post.getCreatedAt() == null ? "" : post.getCreatedAt().toString())).toList());
        result.put("recent_intel_comments", newsComments.findByUserIdOrderByCreatedAtDesc(user.getUserId()).stream().limit(5)
                .map(comment -> Map.of("id", comment.getId(), "body", comment.getBody(), "status", comment.getStatus(), "created_at", comment.getCreatedAt() == null ? "" : comment.getCreatedAt().toString())).toList());
        return result;
    }

    @Transactional
    public Map<String,Object> changeStatus(String identifier, String status) {
        if (!"active".equals(status) && !"suspended".equals(status)) {
            throw new IllegalArgumentException("invalid_account_status");
        }
        User actor = currentUser.requireAdmin();
        User user = resolve(identifier);
        currentUser.assertCanManage(actor, user);
        user.setStatus(status);
        if ("active".equals(status)) { user.setBanReason(null); user.setBannedUntil(null); }
        User saved = users.save(user);
        if ("suspended".equals(status)) {
            authService.revokeAllSessions(saved.getUserId());
        }
        return summary(saved);
    }

    /** Bans an account: status=banned + reason (+ optional temporary expiry). Sessions revoked immediately. */
    @Transactional
    public Map<String,Object> ban(String identifier, String reason, java.time.Instant until) {
        User actor = currentUser.requireAdmin();
        User user = resolve(identifier);
        currentUser.assertCanManage(actor, user);
        if (until != null && until.isBefore(java.time.Instant.now())) {
            throw new IllegalArgumentException("ban_expiry_in_past");
        }
        user.setStatus("banned");
        user.setBanReason(reason == null || reason.isBlank() ? null : reason.trim());
        user.setBannedUntil(until);
        User saved = users.save(user);
        authService.revokeAllSessions(saved.getUserId());
        return summary(saved);
    }

    /** Lifts a ban (also covers suspended → active when no status change needed). */
    @Transactional
    public Map<String,Object> unban(String identifier) {
        User actor = currentUser.requireAdmin();
        User user = resolve(identifier);
        currentUser.assertCanManage(actor, user);
        user.setStatus("active");
        user.setBanReason(null);
        user.setBannedUntil(null);
        return summary(users.save(user));
 }

    /**
     * Role management (user | admin | superuser) is OWNER-ONLY.
     *
     * Promotion to superadmin and every demotion is an ownership decision;
     * a superadmin's inherent power is limited to suspending regular admins
     * (see changeStatus), not to reshaping the staff hierarchy.
     *
     * Invariant: the system always keeps EXACTLY ONE owner. The owner's own
     * role can never be changed here (god mode); ownership moves only
     * through transferOwnership().
     */
    @Transactional
    public Map<String,Object> changeRole(String identifier, String role, Long actorUserId) {
        if (!"user".equals(role) && !"admin".equals(role) && !"superuser".equals(role)) {
            throw new IllegalArgumentException("invalid_role");
        }
        User actor = currentUser.requireOwner();
        User user = resolve(identifier);
        currentUser.assertCanManage(actor, user);
        if (user.isOwner()) {
            // god mode: the one and only owner is untouchable - not by a
            // superuser, not even by the owner itself via this endpoint
            throw new ForbiddenException("owner_is_untouchable");
        }
        boolean demotion = "user".equals(role)
                || ("admin".equals(role) && user.isSuperAdmin());
        user.setAdmin("admin".equals(role) || "superuser".equals(role));
        user.setSuperAdmin("superuser".equals(role));
        User saved = users.save(user);
        if (demotion) {
            // any demotion takes effect immediately
            authService.revokeAllSessions(saved.getUserId());
        }
        return summary(saved);
    }

    /**
     * Owner-only god action: transfers the owner flag to another account.
     * There is always exactly one owner; the transfer moves it atomically.
     */
    /** Send a one-time code to the current owner's verified phone before a transfer. */
    public Map<String,Object> requestOwnershipTransferCode() {
        User actor = currentUser.requireOwner();
        if (actor.getPhone() == null || actor.getPhone().isBlank() || actor.getPhoneVerifiedAt() == null) {
            throw new ForbiddenException("owner_phone_must_be_verified");
        }
        Map<String,Object> result = authService.sendVerificationCode(actor.getPhone(), "ownerTransfer");
        Map<String,Object> response = new LinkedHashMap<>(result);
        response.put("phone_masked", maskPhone(actor.getPhone()));
        return response;
    }

    @Transactional
    public Map<String,Object> transferOwnership(String identifier, String code) {
        User actor = currentUser.requireOwner();
        if (actor.getPhone() == null || actor.getPhone().isBlank() || actor.getPhoneVerifiedAt() == null) {
            throw new ForbiddenException("owner_phone_must_be_verified");
        }
        // validateOtp consumes the OTP on success, so the same code cannot authorize a second transfer.
        authService.validateOtp(actor.getPhone(), "ownerTransfer", code);
        User target = resolve(identifier);
        if (target.getUserId().equals(actor.getUserId())) return summary(actor);
        users.findFirstByOwnerTrue().ifPresent(currentOwner -> {
            currentOwner.setOwner(false);
            currentOwner.setAdmin(true);
            currentOwner.setSuperAdmin(true);
            users.save(currentOwner);
        });
        target.setOwner(true);
        target.setAdmin(true);
        target.setSuperAdmin(true);
        User saved = users.save(target);
        authService.revokeAllSessions(saved.getUserId());
        authService.revokeAllSessions(actor.getUserId());
        return summary(saved);
    }

    private String maskPhone(String phone) {
        String digits = phone.replaceAll("\\D", "");
        if (digits.length() < 5) return "***";
        return digits.substring(0, Math.min(3, digits.length())) + "*****" + digits.substring(digits.length() - 2);
    }

    @Transactional
    public Map<String,Object> setUploadLimit(String identifier, Integer limitMb) {
        User actor = currentUser.requireSuperuser();
        User target = resolve(identifier);
        currentUser.assertCanManage(actor, target);
        if (target.isOwner() || target.isSuperAdmin()) {
            throw new ForbiddenException("upload_limit_exempt_account");
        }
        if (limitMb == null || limitMb < 1 || limitMb > 1024) {
            throw new IllegalArgumentException("upload_limit_must_be_1_to_1024_mb");
        }
        target.setUploadLimitMb(limitMb);
        return details(users.save(target).getExternalId());
    }

    private User resolve(String identifier) {
        if (identifier == null || identifier.isBlank()) throw new NotFoundException("user_not_found");
        try {
            User byId = users.findById(Long.valueOf(identifier)).orElse(null);
            if (byId != null) return byId;
        } catch (NumberFormatException ignored) { }
        return users.findByExternalId(identifier).orElseThrow(() -> new NotFoundException("user_not_found"));
    }

    private Map<String,Object> summary(User user) { return summary(user, null); }

    private Map<String,Object> summary(User user, Map<String,Object> gam) {
        Map<String,Object> row = new LinkedHashMap<>();
        row.put("id", user.getExternalId());
        row.put("database_id", user.getUserId());
        row.put("username", user.getUsername());
        row.put("display_name", user.getDisplayName());
        row.put("avatar_url", user.getAvatarUrl());
        row.put("email", user.getEmail());
        row.put("phone", user.getPhone());
        row.put("status", user.getStatus());
        row.put("ban_reason", user.getBanReason());
        row.put("banned_until", user.getBannedUntil() == null ? null : user.getBannedUntil().toString());
        row.put("is_admin", user.isAdmin() || user.isSuperAdmin() || user.isOwner());
        row.put("is_superuser", user.isSuperAdmin() || user.isOwner());
        row.put("is_owner", user.isOwner());
        row.put("bad_sport", user.isBadSport());
        row.put("bad_sport_reason", user.getBadSportReason());
        row.put("bad_sport_until", user.getBadSportUntil() == null ? null : user.getBadSportUntil().toString());
        row.put("bad_sport_strikes", user.getBadSportStrikes());
        row.put("verified", user.isVerified());
        row.put("developer", user.isDeveloperTag());
        row.put("publisher", user.isPublisher());
        row.put("wallet_balance", user.getWalletBalance());
        row.put("created_at", user.getCreatedAt() == null ? null : user.getCreatedAt().toString());
        row.put("two_factor_enabled", user.getTwoFactorChannel() != null && !"none".equals(user.getTwoFactorChannel()));
        if (gam != null) {
            row.put("level", gam.get("level"));
            row.put("xp", gam.get("xp"));
            row.put("rank", gam.get("rank"));
            row.put("tier", gam.get("tier"));
            row.put("paid_purchases", gam.get("paid_purchases"));
        }
        return row;
    }
}
