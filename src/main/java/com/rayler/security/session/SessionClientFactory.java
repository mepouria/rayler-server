package com.rayler.security.session;

import ir.mira.security.session.SessionClient;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
public class SessionClientFactory {

    public SessionClient from(HttpServletRequest request) {
        String userAgent = value(request.getHeader("User-Agent"));
        String platformHeader = value(request.getHeader("Sec-CH-UA-Platform"));
        String platform = platformHeader.isBlank() ? detectPlatform(userAgent) : unquote(platformHeader);
        String device = detectDevice(userAgent, request.getHeader("Sec-CH-UA-Mobile"));
        String name = value(request.getHeader("X-Client-Name"));
        if (name.isBlank()) {
            name = "Rayler Web";
        }
        return new SessionClient(limit(name, 64), limit(device, 64), limit(platform, 64));
    }

    private static String detectDevice(String ua, String mobileHint) {
        if ("?1".equals(mobileHint)) {
            return "Mobile";
        }
        String value = ua.toLowerCase(Locale.ROOT);
        if (value.contains("ipad") || value.contains("tablet")) {
            return "Tablet";
        }
        if (value.contains("mobile") || value.contains("android") || value.contains("iphone")) {
            return "Mobile";
        }
        return "Desktop";
    }

    private static String detectPlatform(String ua) {
        String value = ua.toLowerCase(Locale.ROOT);
        if (value.contains("windows")) {
            return "Windows";
        }
        if (value.contains("android")) {
            return "Android";
        }
        if (value.contains("iphone") || value.contains("ipad") || value.contains("ios")) {
            return "iOS";
        }
        if (value.contains("mac os") || value.contains("macintosh")) {
            return "macOS";
        }
        if (value.contains("linux")) {
            return "Linux";
        }
        return "Unknown";
    }

    private static String value(String v) {
        return v == null ? "" : v.trim();
    }

    private static String unquote(String v) {
        return v.replace("\"", "").trim();
    }

    private static String limit(String v, int max) {
        return v.length() <= max ? v : v.substring(0, max);
    }
}