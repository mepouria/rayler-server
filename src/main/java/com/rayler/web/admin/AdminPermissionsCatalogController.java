package com.rayler.web.admin;

import com.rayler.domain.user.User;
import com.rayler.security.AdminPermissionsService;
import com.rayler.security.CurrentUser;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only view of the effective admin permission catalog. Every admin can
 * read their own permissions here so the panel can hide menu items they lack
 * access to; editing stays owner-only in AdminPermissionsController.
 */
@RestController
public class AdminPermissionsCatalogController {

    private final AdminPermissionsService permissions;
    private final CurrentUser current;

    public AdminPermissionsCatalogController(AdminPermissionsService permissions, CurrentUser current) {
        this.permissions = permissions;
        this.current = current;
    }

    @GetMapping("/v1/admin/my-permissions")
    public ResponseEntity<?> myPermissions() {
        User caller = current.requireAdmin();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sections", AdminPermissionsService.SECTIONS);
        result.put("levels", List.of("none", "read", "write"));
        result.put("permissions", permissions.effectivePermissions(caller));
        result.put("is_owner", caller.isOwner());
        result.put("is_superuser", caller.isSuperAdmin() || caller.isOwner());
        return ResponseEntity.ok(result);
    }
}
