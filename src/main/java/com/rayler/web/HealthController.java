package com.rayler.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HealthController {
    @GetMapping("/")
    public Map<String, Object> root() {
        return Map.of("name", "Rayler License Server", "version", "2.1.0", "status", "ok");
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("status", "healthy");
    }

    @GetMapping("/v1/health")
    public Map<String, Object> versionedHealth() {
        return Map.of("ok", true, "service", "rayler-server", "status", "healthy");
    }
}
