package com.rayler.security;

import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.AccountBannedException;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.InvalidCredentialsException;
import com.rayler.security.authentication.RaylerPrincipal;
import com.rayler.util.MessageUtil;
import ir.mira.security.spring.MiraAuthentication;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class CurrentUser {

    private final UserRepository users;
    private final MessageUtil messages;

    public CurrentUser(UserRepository users, MessageUtil messages) {
        this.users = users;
        this.messages = messages;
    }

    /** Returns the active account ID for authenticated requests, or null for guests. */
    public Long optionalUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(String.valueOf(auth.getPrincipal()))) return null;
        return requireUserId();
    }

    public Long requireUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            throw new InvalidCredentialsException("unauthorized");
        }
        if (auth instanceof MiraAuthentication mira) {
            Object principal = mira.getPrincipal();
            if (principal instanceof RaylerPrincipal rp) {
                return requireActiveUser(rp.getSubject());
            }
            if (principal instanceof ir.mira.security.authentication.AuthenticationPrincipal<?> ap) {
                Object sub = ap.getSubject();
                if (sub instanceof Long l) return requireActiveUser(l);
                if (sub instanceof Number n) return requireActiveUser(n.longValue());
                if (sub != null) return requireActiveUser(Long.parseLong(sub.toString()));
            }
        }
        Object p = auth.getPrincipal();
        if (p instanceof RaylerPrincipal rp) return requireActiveUser(rp.getSubject());
        throw new InvalidCredentialsException("unauthorized");
    }

    private Long requireActiveUser(Long userId) {
        User user = users.findById(userId)
                .orElseThrow(() -> new InvalidCredentialsException("unauthorized"));
        if ("banned".equals(user.getStatus())) throw new AccountBannedException(banMessage(user));
        if (!"active".equals(user.getStatus())) throw new ForbiddenException("account_not_active");
        return userId;
    }

    /** Localized ban message with reason and (if temporary) expiry — same wording as the login path. */
    private String banMessage(User user) {
        String reason = user.getBanReason() == null || user.getBanReason().isBlank() ? null : user.getBanReason().trim();
        java.time.Instant until = user.getBannedUntil();
        if (until != null) {
            String date = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(java.time.ZoneId.systemDefault()).format(until);
            return reason != null ? messages.format("account_banned_until_reason", date, reason) : messages.format("account_banned_until", date);
        }
        return reason != null ? messages.format("account_banned_reason", reason) : messages.get("account_banned");
    }

    public User requireUser() {
        return users.findById(requireUserId())
                .orElseThrow(() -> new InvalidCredentialsException("unauthorized"));
    }

    public User requireAdmin() {
        User user = requireUser();
        if ((!user.isAdmin() && !user.isSuperAdmin() && !user.isOwner()) || !"active".equals(user.getStatus())) {
            throw new ForbiddenException("admin_required");
        }
        return user;
    }

    /** Only superusers (and the owner) manage admin accounts, roles and permissions. */
    public User requireSuperuser() {
        User user = requireUser();
        if ((!user.isSuperAdmin() && !user.isOwner()) || !"active".equals(user.getStatus())) {
            throw new ForbiddenException("superuser_required");
        }
        return user;
    }

    /** Owner-only: god-mode operations (transfer ownership, modify any admin). */
    public User requireOwner() {
        User user = requireUser();
        if (!user.isOwner() || !"active".equals(user.getStatus())) {
            throw new ForbiddenException("owner_required");
        }
        return user;
    }

    public boolean isSuperuser(Long userId) {
        return users.findById(userId).map(u -> u.isSuperAdmin() || u.isOwner()).orElse(false);
    }

    public boolean isOwner(Long userId) {
        return users.findById(userId).map(User::isOwner).orElse(false);
    }

    /**
     * Hierarchy guard for any management action performed by {@code actor} on {@code target}:
     *  - the owner target is untouchable by everyone (except by the owner itself);
     *  - a regular admin may act only on plain users (no managerial power over admins);
     *  - a superadmin may suspend/manage regular admins, but never themselves or
     *    other superadmins (only the owner touches superadmins);
     *  - the owner may act on everyone.
     */
    public void assertCanManage(User actor, User target) {
        if (target.isOwner()) {
            if (!actor.isOwner()) throw new ForbiddenException("owner_is_untouchable");
            return;
        }
        if (actor.isOwner()) return;
        boolean targetSuper = target.isSuperAdmin();
        boolean targetAdmin = target.isAdmin() || targetSuper;
        if (!actor.isSuperAdmin()) {
            if (targetAdmin) throw new ForbiddenException("superuser_required");
            return;
        }
        // actor is superadmin: other superadmins (and itself) are off-limits
        if (targetSuper) {
            throw new ForbiddenException("superuser_is_untouchable");
        }
    }
}
