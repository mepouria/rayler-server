package com.rayler.config;

import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * Enforces the single-owner invariant on every startup:
 *
 *   - exactly ONE owner must exist (neither "at least one superuser" nor
 *     "at least one admin" is required - the owner is above both);
 *   - the owner always carries admin + superuser flags as well;
 *   - multiple owners (e.g. after manual SQL edits) collapse to the oldest one;
 *   - zero owners self-heals: RAYLER_OWNER_EMAIL wins, then the oldest
 *     superuser, then the oldest admin, then the oldest active account.
 *
 * Repair actions are logged loudly so operators can see what happened.
 */
@Component
public class OwnerInvariantGuardian implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OwnerInvariantGuardian.class);

    private final UserRepository users;

    @Value("${rayler.security.owner-email:}")
    private String ownerEmail;

    public OwnerInvariantGuardian(UserRepository users) {
        this.users = users;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<User> owners = users.findAllByOwnerTrue();

        if (owners.size() == 1) {
            normalize(owners.get(0));
            return;
        }

        if (owners.size() > 1) {
            User kept = owners.stream()
                    .min(Comparator.comparing(OwnerInvariantGuardian::createdAtOf)
                            .thenComparing(User::getUserId))
                    .orElseThrow();
            for (User extra : owners) {
                if (extra.getUserId().equals(kept.getUserId())) continue;
                extra.setOwner(false);
                extra.setSuperAdmin(true); // demoted extra owners stay superusers
                users.save(extra);
                log.warn("[owner-invariant] multiple owners found; '{}' (id {}) demoted to superuser",
                        extra.getUsername() != null ? extra.getUsername() : extra.getEmail(), extra.getUserId());
            }
            normalize(kept);
            log.warn("[owner-invariant] owner retained: '{}' (id {})",
                    kept.getUsername() != null ? kept.getUsername() : kept.getEmail(), kept.getUserId());
            return;
        }

        // zero owners -> self-heal
        promoteOwner();
    }

    private void promoteOwner() {
        User candidate = null;
        String reason = null;

        if (ownerEmail != null && !ownerEmail.isBlank()) {
            String email = ownerEmail.trim();
            candidate = users.findByEmailIgnoreCase(email).orElse(null);
            reason = "rayler.security.owner-email=" + email;
        }
        if (candidate == null) {
            candidate = users.findFirstBySuperAdminTrueOrderByCreatedAtAsc().orElse(null);
            reason = "oldest superuser";
        }
        if (candidate == null) {
            candidate = users.findFirstByAdminTrueOrderByCreatedAtAsc().orElse(null);
            reason = "oldest admin";
        }
        if (candidate == null) {
            candidate = users.findFirstByStatusOrderByCreatedAtAsc("active").orElse(null);
            reason = "oldest active account (last resort)";
        }

        if (candidate == null) {
            log.error("[owner-invariant] no owner exists and no account could be promoted automatically");
            return;
        }

        candidate.setOwner(true);
        candidate.setAdmin(true);
        candidate.setSuperAdmin(true);
        users.save(candidate);
        log.warn("[owner-invariant] no owner existed; promoted '{}' (id {}) as system owner ({})",
                candidate.getUsername() != null ? candidate.getUsername() : candidate.getEmail(),
                candidate.getUserId(), reason);
    }

    /** The owner is always at least a superuser - repairs rows edited by hand. */
    private void normalize(User owner) {
        if (!owner.isAdmin() || !owner.isSuperAdmin()) {
            owner.setAdmin(true);
            owner.setSuperAdmin(true);
            users.save(owner);
            log.info("[owner-invariant] owner flags normalized (admin/superuser enabled) for id {}",
                    owner.getUserId());
        }
    }

    private static Instant createdAtOf(User user) {
        return user.getCreatedAt() == null ? Instant.EPOCH : user.getCreatedAt();
    }
}
