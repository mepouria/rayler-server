package com.rayler.web.admin;

import com.rayler.admin.AdminAccountService;
import com.rayler.admin.AdminAuditService;
import com.rayler.security.CurrentUser;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/v1/admin/accounts")
@MiraAuthorize(roles = {"admin", "superuser"})
public class AdminAccountController {
    private final AdminAccountService accounts;
    private final AdminAuditService audit;
    private final CurrentUser currentUser;
    private final com.rayler.gamification.ProfanityGuard profanity;

    public AdminAccountController(AdminAccountService accounts, AdminAuditService audit, CurrentUser currentUser,
                                  com.rayler.gamification.ProfanityGuard profanity) {
        this.accounts = accounts;
        this.audit = audit;
        this.currentUser = currentUser;
        this.profanity = profanity;
    }

    @GetMapping
    public Object list(@RequestParam(required = false) String q,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String role,
                       @RequestParam(defaultValue = "30") int limit,
                       @RequestParam(defaultValue = "0") int offset) {
        currentUser.requireAdmin();
        return accounts.search(q, status, role, limit, offset);
    }

    @GetMapping("/{accountId}")
    public Object details(@PathVariable String accountId) {
        currentUser.requireAdmin();
        return accounts.details(accountId);
    }

    @PatchMapping("/{accountId}/status")
    public ResponseEntity<?> status(@PathVariable String accountId, @RequestBody Map<String,String> body) {
        String status = body == null ? null : body.get("status");
        Object updated = accounts.changeStatus(accountId, status);
        var admin = currentUser.requireAdmin();
        audit.record(admin.getExternalId(), "account_status_changed", "account", accountId,
                Map.of("status", status));
        return ResponseEntity.ok(updated);
    }

    /** Ban an account (permanent by default; with duration_days/until = temporary). */
    @PostMapping("/{accountId}/ban")
    public ResponseEntity<?> ban(@PathVariable String accountId, @RequestBody(required = false) Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
        java.time.Instant until = parseBanExpiry(body);
        Object updated = accounts.ban(accountId, reason, until);
        var admin = currentUser.requireAdmin();
        audit.record(admin.getExternalId(), "account_banned", "account", accountId,
                Map.of("reason", reason == null ? "" : reason, "until", until == null ? "permanent" : until.toString()));
        return ResponseEntity.ok(updated);
    }

    /** Lifts a ban / restores the account to active. */
    @PostMapping("/{accountId}/unban")
    public ResponseEntity<?> unban(@PathVariable String accountId) {
        Object updated = accounts.unban(accountId);
        var admin = currentUser.requireAdmin();
        audit.record(admin.getExternalId(), "account_unbanned", "account", accountId, Map.of());
        return ResponseEntity.ok(updated);
    }

    /** Toggle the bad-sport restriction (community/comment block, distinct from a ban).
     *  Optional "days" makes it temporary; null/0 = permanent while enabled. */
    @PatchMapping("/{accountId}/bad-sport")
    public ResponseEntity<?> badSport(@PathVariable String accountId, @RequestBody Map<String, Object> body) {
        boolean enabled = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("enabled", body.getOrDefault("on", false))));
        String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
        Integer days = null;
        Object daysRaw = body == null ? null : body.get("days");
        if (daysRaw != null && !String.valueOf(daysRaw).isBlank()) {
            try { days = Integer.parseInt(String.valueOf(daysRaw)); } catch (NumberFormatException ignored) { }
        }
        Long targetId = accounts.databaseIdOf(accountId);
        var admin = currentUser.requireAdmin();
        if (enabled) {
            profanity.setManually(targetId, true, reason, days, admin.getUserId());
        } else {
            profanity.setManually(targetId, false, reason, null, admin.getUserId());
        }
        audit.record(admin.getExternalId(), enabled ? "bad_sport_enabled" : "bad_sport_disabled", "account", accountId,
                Map.of("reason", reason == null ? "" : reason));
        return ResponseEntity.ok(accounts.details(accountId));
    }

    /** Grant or revoke the blue verification tick (admins only, no task behind it). */
    @PatchMapping("/{accountId}/verified")
    public ResponseEntity<?> verified(@PathVariable String accountId, @RequestBody Map<String, Object> body) {
        boolean on = Boolean.parseBoolean(String.valueOf(body == null ? false : body.getOrDefault("on", body.getOrDefault("verified", false))));
        Object updated = accounts.setTag(accountId, "verified", on);
        var admin = currentUser.requireAdmin();
        audit.record(admin.getExternalId(), on ? "account_verified" : "account_unverified", "account", accountId, Map.of());
        return ResponseEntity.ok(updated);
    }

    /** Grant or revoke the developer tag (admins only). */
    @PatchMapping("/{accountId}/developer")
    public ResponseEntity<?> developer(@PathVariable String accountId, @RequestBody Map<String, Object> body) {
        boolean on = Boolean.parseBoolean(String.valueOf(body == null ? false : body.getOrDefault("on", body.getOrDefault("developer", false))));
        Object updated = accounts.setTag(accountId, "developer", on);
        var admin = currentUser.requireAdmin();
        audit.record(admin.getExternalId(), on ? "account_developer_tag" : "account_developer_tag_removed", "account", accountId, Map.of());
        return ResponseEntity.ok(updated);
    }

    /** Grant or revoke the publisher role (Intel + community content creator). */
    @PatchMapping("/{accountId}/publisher")
    public ResponseEntity<?> publisher(@PathVariable String accountId, @RequestBody Map<String, Object> body) {
        boolean on = Boolean.parseBoolean(String.valueOf(body == null ? false : body.getOrDefault("on", body.getOrDefault("publisher", false))));
        Object updated = accounts.setTag(accountId, "publisher", on);
        var admin = currentUser.requireAdmin();
        audit.record(admin.getExternalId(), on ? "account_publisher_granted" : "account_publisher_revoked", "account", accountId, Map.of());
        return ResponseEntity.ok(updated);
    }

    private static java.time.Instant parseBanExpiry(Map<String, Object> body) {
        if (body == null) return null;
        Object days = body.getOrDefault("duration_days", body.get("durationDays"));
        Object until = body.getOrDefault("until", body.get("banned_until"));
        if (until != null && !String.valueOf(until).isBlank()) {
            return java.time.Instant.parse(String.valueOf(until));
        }
        if (days != null && !String.valueOf(days).isBlank() && !"0".equals(String.valueOf(days))) {
            return java.time.Instant.now().plus(java.time.Duration.ofDays(Long.parseLong(String.valueOf(days))));
        }
        return null; // permanent
    }

    @MiraAuthorize(roles = "superuser")
    @PatchMapping("/{accountId}/upload-limit")
    public ResponseEntity<?> uploadLimit(@PathVariable String accountId, @RequestBody Map<String,Object> body) {
        Object raw = body == null ? null : body.get("limit_mb");
        Integer limit = raw == null ? null : Integer.valueOf(String.valueOf(raw));
        return ResponseEntity.ok(accounts.setUploadLimit(accountId, limit));
    }

    /** Owner-only: promote / demote account roles (user | admin | superuser). */
    @MiraAuthorize(roles = "owner")
    @PatchMapping("/{accountId}/role")
    public ResponseEntity<?> changeRole(@PathVariable String accountId, @RequestBody Map<String,String> body) {
        var owner = currentUser.requireOwner();
        String role = body == null ? null : body.get("role");
        Object updated = accounts.changeRole(accountId, role, owner.getUserId());
        audit.record(owner.getExternalId(), "account_role_changed", "account", accountId,
                Map.of("role", role == null ? "" : role));
        return ResponseEntity.ok(updated);
    }

    /** Owner-only: send an OTP to the current owner's verified phone. */
    @MiraAuthorize(roles = "owner")
    @PostMapping("/transfer-ownership/request")
    public ResponseEntity<?> requestOwnershipTransferCode() {
        currentUser.requireOwner();
        return ResponseEntity.ok(accounts.requestOwnershipTransferCode());
    }

    /** Owner-only: transfer ownership after verifying the OTP sent to the current owner. */
    @MiraAuthorize(roles = "owner")
    @PostMapping("/{accountId}/transfer-ownership")
    public ResponseEntity<?> transferOwnership(@PathVariable String accountId, @RequestBody Map<String,String> body) {
        var owner = currentUser.requireOwner();
        String code = body == null ? null : body.get("code");
        Object updated = accounts.transferOwnership(accountId, code);
        audit.record(owner.getExternalId(), "ownership_transferred", "account", accountId, Map.of("otp_verified", true));
        return ResponseEntity.ok(updated);
    }
}
