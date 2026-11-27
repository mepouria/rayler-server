package com.rayler.web.admin;

import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.security.AdminPermissionsService;
import com.rayler.security.CurrentUser;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Owner-only management of granular admin permissions:
 * which admin can access which panel section, and at what level (read/write).
 */
@RestController
@RequestMapping("/v1/admin/admin-permissions")
public class AdminPermissionsController {

    private final AdminPermissionsService permissions;
    private final CurrentUser current;
    private final UserRepository users;

    public AdminPermissionsController(AdminPermissionsService permissions, CurrentUser current, UserRepository users) {
        this.permissions = permissions;
        this.current = current;
        this.users = users;
    }

    /** Full admin list with their permission maps (owner only). */
    @GetMapping
    @MiraAuthorize(roles = "owner")
    public ResponseEntity<?> list() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sections", AdminPermissionsService.SECTIONS);
        result.put("levels", List.of("none", "read", "write"));
        result.put("items", permissions.adminList());
        return ResponseEntity.ok(result);
    }

    @PutMapping("/{userId}")
    public ResponseEntity<?> update(@PathVariable Long userId, @RequestBody Map<String, Object> body) {
        current.requireOwner();
        return ResponseEntity.ok(permissions.setPermissions(userId, body));
    }

    @DeleteMapping("/{userId}")
    public ResponseEntity<?> reset(@PathVariable Long userId) {
        current.requireOwner();
        return ResponseEntity.ok(permissions.clearPermissions(userId));
    }
}
