package com.rayler.web.admin;

import com.rayler.license.LicenseService;
import com.rayler.admin.AdminAuditService;
import com.rayler.security.CurrentUser;
import ir.mira.authorization.MiraAuthorize;
import com.rayler.util.BaseResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/v1/admin/licenses")
public class AdminLicenseController {
    private final LicenseService licenses;
    private final CurrentUser currentUser;
    private final AdminAuditService audit;

    public AdminLicenseController(LicenseService licenses, CurrentUser currentUser, AdminAuditService audit) {
        this.licenses = licenses;
        this.currentUser = currentUser;
        this.audit = audit;
    }

    /** Java-native creation endpoint retained for existing clients. */
    @PostMapping
    public ResponseEntity<?> create(@RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        return BaseResponse.created(licenses.adminCreate(body, admin.getUsername()), "created");
    }

    @GetMapping
    public ResponseEntity<?> list(
            @RequestParam(required = false, name = "product_id") String productId,
            @RequestParam(required = false, name = "productId") String productIdCamel,
            @RequestParam(required = false , name = "status") String status,
            @RequestParam(required = false , name = "source") String source,
            @RequestParam(required = false, name = "owner_account_id") String ownerId,
            @RequestParam(required = false, name = "owner_email") String ownerEmail,
            @RequestParam(required = false , name = "q") String q,
            @RequestParam(defaultValue = "50" , name = "limit") int limit,
            @RequestParam(defaultValue = "0", name = "offset") int offset) {
        currentUser.requireAdmin();
        return ResponseEntity.ok(licenses.adminListFiltered(productId == null ? productIdCamel : productId,
                status, source, ownerId, ownerEmail, q, limit, offset));
    }

    @PostMapping("/custom")
    public ResponseEntity<?> custom(@RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        Object created = licenses.adminCreateCustom(body, admin.getExternalId());
        audit.record(admin.getExternalId(), "license_custom_created", "license", String.valueOf(body.getOrDefault("product_id", "")), Map.of("owner_account_id", String.valueOf(body.getOrDefault("owner_account_id", ""))));
        return ResponseEntity.ok(created);
    }

    @GetMapping("/{licenseId}")
    public ResponseEntity<?> details(@PathVariable("licenseId") String licenseId) {
        currentUser.requireAdmin();
        return ResponseEntity.ok(licenses.adminDetails(licenseId));
    }

    @PostMapping("/revoke")
    public ResponseEntity<?> revoke(@RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        Object id = body.getOrDefault("license_id", body.get("licenseId"));
        Object key = body.getOrDefault("license_key", body.get("licenseKey"));
        String reason = body.get("reason") == null ? null : String.valueOf(body.get("reason"));
        String target = id == null ? "license-key" : String.valueOf(id);
        Object result = id != null ? licenses.adminChangeStatus(String.valueOf(id), "revoked", reason) : licenses.adminChangeStatusByKey(key == null ? null : String.valueOf(key), "revoked", reason);
        audit.record(admin.getExternalId(), "license_revoked", "license", target, Map.of("reason", reason == null ? "" : reason));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/{licenseId}/suspend")
    public ResponseEntity<?> suspend(@PathVariable("licenseId") String licenseId, @RequestBody(required = false) Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
        Object result = licenses.adminChangeStatus(licenseId, "suspended", reason);
        audit.record(admin.getExternalId(), "license_suspended", "license", licenseId, Map.of("reason", reason == null ? "" : reason));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/{licenseId}/reactivate")
    public ResponseEntity<?> reactivate(@PathVariable("licenseId") String licenseId) {
        var admin = currentUser.requireAdmin();
        Object result = licenses.adminChangeStatus(licenseId, "active", null);
        audit.record(admin.getExternalId(), "license_reactivated", "license", licenseId, Map.of());
        return ResponseEntity.ok(result);
    }

    @PostMapping("/{licenseId}/seat-limit")
    public ResponseEntity<?> seatLimit(@PathVariable("licenseId") String licenseId, @RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        Object n = body.getOrDefault("seat_limit", body.get("seatLimit"));
        if (n == null) throw new IllegalArgumentException("seat_limit_required");
        Object result = licenses.adminSeatLimit(licenseId, Integer.parseInt(String.valueOf(n)));
        audit.record(admin.getExternalId(), "license_seat_limit_changed", "license", licenseId, Map.of("seat_limit", n));
        return ResponseEntity.ok(result);
    }

    /** Rotates the license key; the old key is archived into the admin-only previous_keys history. */
    @PostMapping("/{licenseId}/rotate-key")
    public ResponseEntity<?> rotateKey(@PathVariable("licenseId") String licenseId, @RequestBody(required = false) Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
        Object result = licenses.adminRotateKey(licenseId, reason);
        audit.record(admin.getExternalId(), "license_key_rotated", "license", licenseId, Map.of("reason", reason == null ? "" : reason));
        return ResponseEntity.ok(result);
    }

    /** Superuser-only repair of the purchased seat ceiling of a license. */
    @MiraAuthorize(roles = "superuser")
    @PostMapping("/{licenseId}/purchased-seats")
    public ResponseEntity<?> purchasedSeats(@PathVariable("licenseId") String licenseId, @RequestBody Map<String, Object> body) {
        var superuser = currentUser.requireSuperuser();
        Object n = body.getOrDefault("purchased_seats", body.get("purchasedSeats"));
        if (n == null) throw new IllegalArgumentException("seat_limit_required");
        Object result = licenses.adminSetPurchasedSeats(Long.valueOf(licenseId), Integer.parseInt(String.valueOf(n)));
        audit.record(superuser.getExternalId(), "license_purchased_seats_changed", "license", licenseId, Map.of("purchased_seats", n));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/extend")
    public ResponseEntity<?> extendByKey(@RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        String key = String.valueOf(body.getOrDefault("license_key", body.get("licenseKey")));
        Object result = licenses.adminExtendByKey(key, duration(body));
        audit.record(admin.getExternalId(), "license_extended", "license", "license-key", Map.of("by", "key"));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/{licenseId}/extend")
    public ResponseEntity<?> extendById(@PathVariable("licenseId") String licenseId, @RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        Object result = licenses.adminExtend(licenseId, duration(body));
        audit.record(admin.getExternalId(), "license_extended", "license", licenseId, Map.of("by", "id"));
        return ResponseEntity.ok(result);
    }

    @PatchMapping("/{licenseId}/features")
    public ResponseEntity<?> setFeatures(@PathVariable("licenseId") String licenseId,
                                         @RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        Object features = body.getOrDefault("features", body.get("featuresJson"));
        Object result = licenses.adminSetFeatures(licenseId, features);
        audit.record(admin.getExternalId(), "license_features_changed", "license", licenseId,
                Map.of("features", features == null ? "[]" : String.valueOf(features)));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/{licenseId}/members/{memberId}/suspend")
    public ResponseEntity<?> suspendMember(@PathVariable String licenseId, @PathVariable String memberId) {
        var admin = currentUser.requireAdmin();
        Object result = licenses.adminSetMemberStatus(licenseId, memberId, "suspended");
        audit.record(admin.getExternalId(), "license_member_suspended", "license_member", memberId, Map.of("license", licenseId));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/{licenseId}/members/{memberId}/reactivate")
    public ResponseEntity<?> reactivateMember(@PathVariable String licenseId, @PathVariable String memberId) {
        var admin = currentUser.requireAdmin();
        Object result = licenses.adminSetMemberStatus(licenseId, memberId, "active");
        audit.record(admin.getExternalId(), "license_member_reactivated", "license_member", memberId, Map.of("license", licenseId));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/{licenseId}/activations/{activationId}/suspend")
    public ResponseEntity<?> suspendActivation(@PathVariable String licenseId, @PathVariable String activationId) {
        var admin = currentUser.requireAdmin();
        Object result = licenses.adminSetActivationStatus(licenseId, activationId, "suspended");
        audit.record(admin.getExternalId(), "license_activation_suspended", "license_activation", activationId, Map.of("license", licenseId));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/{licenseId}/activations/{activationId}/reactivate")
    public ResponseEntity<?> reactivateActivation(@PathVariable String licenseId, @PathVariable String activationId) {
        var admin = currentUser.requireAdmin();
        Object result = licenses.adminSetActivationStatus(licenseId, activationId, "active");
        audit.record(admin.getExternalId(), "license_activation_reactivated", "license_activation", activationId, Map.of("license", licenseId));
        return ResponseEntity.ok(result);
    }

    @GetMapping("/{licenseId}/members")
    public ResponseEntity<?> members(@PathVariable("licenseId") String licenseId) {
        currentUser.requireAdmin();
        return ResponseEntity.ok(licenses.adminMembers(licenseId));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<?> setStatus(@PathVariable("id") String id, @RequestBody Map<String, String> body) {
        currentUser.requireAdmin();
        return BaseResponse.ok(licenses.adminChangeStatus(id, body.get("status"), null), "updated");
    }

    private static Long duration(Map<String, Object> body) {
        String[] names = {"duration_seconds", "duration_minutes", "duration_hours", "duration_days", "duration_months"};
        long[] factors = {1, 60, 3600, 86400, 30L * 86400};
        Long seconds = null;
        for (int i = 0; i < names.length; i++) {
            Object value = body.get(names[i]);
            if (value == null && names[i].equals("duration_seconds")) value = body.get("durationSeconds");
            if (value == null) continue;
            if (seconds != null) throw new IllegalArgumentException("provide_exactly_one_extension_duration");
            seconds = Math.multiplyExact(Long.parseLong(String.valueOf(value)), factors[i]);
        }
        return seconds;
    }
}
