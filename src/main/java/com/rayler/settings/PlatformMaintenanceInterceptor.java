package com.rayler.settings;

import com.rayler.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Set;

/** Server-side platform maintenance gate. Owner/superuser retain an authenticated recovery path. */
@Component
public final class PlatformMaintenanceInterceptor implements HandlerInterceptor {
    private static final Set<String> AUTH_RECOVERY_ENDPOINTS = Set.of(
            "/v1/health", "/v1/public/config", "/v1/auth/login", "/v1/auth/login/2fa",
            "/v1/auth/refresh", "/v1/auth/me", "/v1/auth/logout", "/v1/auth/verification-codes", "/v1/auth/verification-codes/verify",
            "/v1/auth/password/recovery", "/v1/auth/password/forgot", "/v1/public-key");
    private final SettingsService settings;
    private final CurrentUser current;

    public PlatformMaintenanceInterceptor(SettingsService settings, CurrentUser current) {
        this.settings = settings; this.current = current;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!"platform".equals(settings.maintenanceMode())) return true;
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;
        String path = request.getRequestURI();
        if (!path.startsWith("/v1/") || AUTH_RECOVERY_ENDPOINTS.contains(path)) return true;
        try {
            Long userId = current.requireUserId();
            if (current.isSuperuser(userId)) return true;
        } catch (RuntimeException ignored) {
            // Maintenance response below intentionally avoids leaking auth details.
        }
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setCharacterEncoding("UTF-8");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"code\":\"platform_maintenance\",\"message\":\"Rayler is temporarily under maintenance.\"}");
        return false;
    }
}
