package com.rayler.security;

import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import ir.mira.authorization.provider.RoleProvider;
import ir.mira.core.actor.Actor;
import ir.mira.core.actor.ActorType;
import ir.mira.core.identifier.SimpleIdentifier;
import ir.mira.security.spring.MiraAuthentication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.security.core.Authentication;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Wires the Rayler account model into the MIRA authorization engine.
 *
 * Roles:
 *  - "superuser" : above admin, manages admin accounts & permissions
 *  - "admin"     : panel administration
 *  - "user"      : every authenticated account
 *
 * Controllers can now rely on @MiraAuthorize(roles = {"admin", "superuser"}) etc.
 */
@Configuration
public class MiraAuthorizationConfig {

    /** Resolves the current Rayler user id from the MIRA authentication token. */
    @Bean
    @Primary
    public ir.mira.authorization.spring.SpringSecurityActorResolver raylerActorResolver() {
        return authentication -> {
            if (!(authentication instanceof MiraAuthentication mira)) return null;
            var principal = mira.getAuthentication() == null ? null : mira.getAuthentication().principal();
            if (principal == null) return null;
            Object subject = principal.getSubject();
            if (subject == null) return null;
            try {
                Long id = subject instanceof Long l ? l
                        : subject instanceof Number n ? n.longValue()
                        : Long.parseLong(subject.toString());
                return new Actor(ActorType.USER, new SimpleIdentifier<>(id));
            } catch (NumberFormatException e) {
                return null;
            }
        };
    }

    /** Maps a Rayler user onto the MIRA role set (fresh from the DB on every check). */
    @Bean
    public RoleProvider raylerRoleProvider(UserRepository users) {
        return actor -> {
            if (actor == null || actor.id() == null) return Set.of();
            Object value = actor.id().value();
            Long userId;
            try {
                userId = value instanceof Long l ? l
                        : value instanceof Number n ? n.longValue()
                        : Long.parseLong(String.valueOf(value));
            } catch (NumberFormatException e) {
                return Set.of();
            }
            User user = users.findById(userId).orElse(null);
            if (user == null || !"active".equals(user.getStatus())) return Set.of();
            Set<String> roles = new LinkedHashSet<>();
            roles.add("user");
            if (user.isAdmin() || user.isSuperAdmin() || user.isOwner()) roles.add("admin");
            if (user.isSuperAdmin() || user.isOwner()) roles.add("superuser");
            if (user.isOwner()) roles.add("owner");
            return roles;
        };
    }
}
