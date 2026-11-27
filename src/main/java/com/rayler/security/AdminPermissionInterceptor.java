package com.rayler.security;

import com.rayler.domain.user.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

/**
 * Enforces the owner-managed per-section admin permissions on /v1/admin/**.
 * GET/HEAD require "read", every other method requires "write".
 * Owner and superusers bypass; the permission manager endpoint itself is
 * owner-only and enforced inside its controller.
 */
@Component
public class AdminPermissionInterceptor implements HandlerInterceptor {

    private final CurrentUser current;
    private final AdminPermissionsService permissions;

    public AdminPermissionInterceptor(CurrentUser current, AdminPermissionsService permissions) {
        this.current = current;
        this.permissions = permissions;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String path = request.getRequestURI();
        if (path == null || !path.startsWith("/v1/admin/")) return true;
        String section = AdminPermissionsService.sectionForPath(path);
        if (section == null || "admin-permissions".equals(section)) return true; // role checks apply inside controllers

        User user;
        try {
            user = current.requireUser();
        } catch (RuntimeException unauthorized) {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setContentType("application/json");
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("{\"detail\":\"unauthorized\"}");
            return false;
        }

        boolean write = !("GET".equalsIgnoreCase(request.getMethod()) || "HEAD".equalsIgnoreCase(request.getMethod()));
        if (permissions.hasAccess(user, section, write)) return true;

        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"detail\":\"admin_section_forbidden\"}");
        return false;
    }
}
