package com.rayler.web.admin;

import com.rayler.security.CurrentUser;
import com.rayler.settings.SettingsService;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Site settings panel: superuser-only configuration of the whole site. */
@RestController
@RequestMapping("/v1/admin/settings")
@MiraAuthorize(roles = {"admin", "superuser"})
public class AdminSettingsController {

    private final SettingsService settings;
    private final CurrentUser currentUser;

    public AdminSettingsController(SettingsService settings, CurrentUser currentUser) {
        this.settings = settings;
        this.currentUser = currentUser;
    }

    @GetMapping
    public ResponseEntity<?> all() {
        currentUser.requireAdmin();
        return ResponseEntity.ok(settings.all());
    }

    @PatchMapping
    public ResponseEntity<?> update(@RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        return ResponseEntity.ok(settings.update(body, admin.getUserId()));
    }

    /** Public flags so the website can warn users before they submit content. */
    @GetMapping("/public")
    public ResponseEntity<?> publicFlags() {
        return ResponseEntity.ok(settings.publicFlags());
    }
}
