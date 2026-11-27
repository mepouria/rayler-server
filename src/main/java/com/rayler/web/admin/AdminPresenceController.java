package com.rayler.web.admin;

import com.rayler.security.CurrentUser;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Backward-compatible endpoint for older admin web bundles.
 * The current admin UI does not consume presence data, so this endpoint
 * validates the caller and returns an acknowledgement without persisting
 * a meaningless heartbeat. Remove after old clients have been retired.
 */
@RestController
@RequestMapping("/v1/admin/presence")
public class AdminPresenceController {

    private final CurrentUser currentUser;

    public AdminPresenceController(CurrentUser currentUser) {
        this.currentUser = currentUser;
    }

    @PostMapping("/heartbeat")
    public Map<String, Object> heartbeat() {
        currentUser.requireAdmin();
        return Map.of("ok", true);
    }
}
