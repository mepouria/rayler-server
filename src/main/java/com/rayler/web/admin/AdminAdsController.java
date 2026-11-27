package com.rayler.web.admin;

import com.rayler.ads.AdService;
import com.rayler.security.CurrentUser;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Admin ads console: campaigns CRUD + stats (views / unique viewers / clicks / CTR). */
@RestController
@RequestMapping("/v1/admin/ads")
@MiraAuthorize(roles = {"admin", "superuser", "owner"})
public class AdminAdsController {

    private final AdService ads;
    private final CurrentUser current;

    public AdminAdsController(AdService ads, CurrentUser current) {
        this.ads = ads; this.current = current;
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false, defaultValue = "0") Integer page,
                                    @RequestParam(required = false, defaultValue = "20") Integer size) {
        current.requireAdmin();
        return ads.adminList(page == null ? 0 : page, size == null ? 20 : size);
    }

    /** Independent placement switches (topbar / footer / inline / video). */
    @GetMapping("/placement-config")
    public Map<String, Object> placementConfig() {
        current.requireAdmin();
        return ads.adminPlacementConfig();
    }

    @PutMapping("/placement-config")
    public Map<String, Object> updatePlacementConfig(@RequestBody Map<String, Object> body) {
        long adminId = current.requireAdmin().getUserId();
        return ads.adminUpdatePlacementConfig(body, adminId);
    }

    @GetMapping("/{externalId}")
    public Map<String, Object> detail(@PathVariable String externalId) {
        current.requireAdmin();
        return ads.adminDetail(externalId);
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, Object> body) {
        long adminId = current.requireAdmin().getUserId();
        return ads.adminCreate(body, adminId);
    }

    @PutMapping("/{externalId}")
    public Map<String, Object> update(@PathVariable String externalId, @RequestBody Map<String, Object> body) {
        current.requireAdmin();
        return ads.adminUpdate(externalId, body);
    }

    @PatchMapping("/{externalId}")
    public Map<String, Object> toggle(@PathVariable String externalId, @RequestBody Map<String, Object> body) {
        current.requireAdmin();
        boolean active = Boolean.parseBoolean(String.valueOf(body == null ? true : body.getOrDefault("active", true)));
        return ads.adminToggle(externalId, active);
    }

    @DeleteMapping("/{externalId}")
    public Map<String, Object> delete(@PathVariable String externalId) {
        current.requireAdmin();
        return ads.adminDelete(externalId);
    }
}
