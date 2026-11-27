package com.rayler.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Gives every visitor (including logged-out guests) a stable anonymous viewer
 * id via a long-lived cookie. Used to deduplicate ad views, Intel and community
 * view counters without spam-reload inflation.
 */
@Component
@Order(5)
public class ViewerIdFilter extends OncePerRequestFilter {

    public static final String COOKIE_NAME = "rayler_vid";
    private static final SecureRandom RANDOM = new SecureRandom();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getRequestURI() != null && request.getRequestURI().startsWith("/v1/")) {
            if (resolve(request) == null) {
                String value = newViewerId();
                Cookie cookie = new Cookie(COOKIE_NAME, value);
                cookie.setPath("/");
                cookie.setHttpOnly(true);
                cookie.setSecure(request.isSecure());
                cookie.setMaxAge(60 * 60 * 24 * 365);
                response.addCookie(cookie);
            }
        }
        chain.doFilter(request, response);
    }

    /** The current viewer key: "u:&lt;userId&gt;" when authenticated, else "g:&lt;cookie&gt;". */
    public static String viewerKey(HttpServletRequest request, Long userId) {
        if (userId != null) return "u:" + userId;
        String cookie = resolve(request);
        if (cookie != null) return "g:" + cookie;
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isBlank()) ip = request.getRemoteAddr();
        return "ip:" + (ip == null ? "unknown" : ip);
    }

    private static String resolve(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName())) {
                String value = cookie.getValue();
                if (value != null && value.matches("[a-f0-9]{32}")) return value;
            }
        }
        return null;
    }

    private static String newViewerId() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
