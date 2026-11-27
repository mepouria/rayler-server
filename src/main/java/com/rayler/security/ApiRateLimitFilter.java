package com.rayler.security;

import ir.mira.cache.Cache;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

/** Fixed-window limits corresponding to the active Python SlowAPI limits. */
@Component
@Order(20)
public class ApiRateLimitFilter extends OncePerRequestFilter {
    private final Cache cache;

    public ApiRateLimitFilter(Cache cache) {
        this.cache = cache;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Limit limit = resolve(request.getMethod(), request.getRequestURI());
        if (limit == null) {
            filterChain.doFilter(request, response);
            return;
        }

        long epochSecond = Instant.now().getEpochSecond();
        long window = Math.floorDiv(epochSecond, 60L);
        String clientIp = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
        String key = "api-rate:" + limit.name + ":" + clientIp + ":" + window;
        long ttl = 60L - Math.floorMod(epochSecond, 60L);
        // check + increment must be atomic; the old read-then-write allowed N
        // concurrent requests to all observe the same `used` value and blow
        // past maxRequests by the concurrency factor.
        synchronized (this) {
            int used = cache.get(key, Integer.class).orElse(0);
            if (used >= limit.maxRequests) {
                response.setStatus(429);
                response.setCharacterEncoding("UTF-8");
                response.setContentType("application/json");
                response.setHeader("Retry-After", String.valueOf(ttl));
                response.getWriter().write("{\"detail\":\"rate_limit_exceeded\",\"retry_after\":" + ttl + "}");
                return;
            }
            cache.put(key, used + 1, Duration.ofSeconds(Math.max(1, ttl)));
        }
        filterChain.doFilter(request, response);
    }

    private static Limit resolve(String method, String path) {
        if ("POST".equals(method) && ("/v1/auth/register".equals(path)
                || "/v1/auth/login".equals(path) || "/v1/auth/refresh".equals(path))) {
            return new Limit("auth", 10);
        }
        if ("POST".equals(method) && "/v1/license/activate".equals(path)) {
            return new Limit("activate", 5);
        }
        if ("POST".equals(method) && "/v1/license/heartbeat".equals(path)) {
            return new Limit("heartbeat", 60);
        }
        if (("POST".equals(method) && "/v1/trial/start".equals(path))
                || ("GET".equals(method) && "/v1/trial/status".equals(path))) {
            return new Limit("trial", 3);
        }
        if ("POST".equals(method) && "/v1/checkout".equals(path)) {
            return new Limit("purchase", 5);
        }
        if ("POST".equals(method) && path.matches("/v1/ads/\\d+/(view|click)")) {
            return new Limit("ads-track", 60);
        }
        if ("POST".equals(method) && ("/v1/wallet/charge".equals(path) || "/v1/wallet/withdraw".equals(path))) {
            return new Limit("wallet", 5);
        }
        return null;
    }

    private record Limit(String name, int maxRequests) { }
}
