package com.rayler.web.admin;

import com.rayler.payment.DiscountService;
import com.rayler.security.CurrentUser;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Admin discount-code management: batch generation, list, toggle, delete. */
@RestController
@RequestMapping("/v1/admin/discounts")
@MiraAuthorize(roles = {"admin", "superuser"})
public class AdminDiscountController {

    private final DiscountService discounts;
    private final CurrentUser currentUser;
    private final com.rayler.notification.NotificationService notifications;

    public AdminDiscountController(DiscountService discounts, CurrentUser currentUser,
                                   com.rayler.notification.NotificationService notifications) {
        this.discounts = discounts;
        this.currentUser = currentUser;
        this.notifications = notifications;
    }

    /** Generate single-use gift codes and send them directly to users. */
    @PostMapping("/bulk-send")
    public ResponseEntity<?> bulkSend(@RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        return ResponseEntity.ok(discounts.bulkSend(body, admin.getUserId(), admin.getUsername(), notifications));
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        List<Map<String, Object>> created = discounts.adminCreate(body, admin.getUserId(), admin.getUsername());
        return ResponseEntity.ok(Map.of("items", created, "count", created.size()));
    }

    @GetMapping
    public ResponseEntity<?> list(@RequestParam(required = false) String q,
                                  @RequestParam(required = false, name = "source") String source) {
        currentUser.requireAdmin();
        return ResponseEntity.ok(discounts.adminList(q, source));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<?> toggle(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        currentUser.requireAdmin();
        boolean active = body.get("active") == null || Boolean.parseBoolean(String.valueOf(body.get("active")));
        return ResponseEntity.ok(discounts.adminToggle(id, active));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id) {
        currentUser.requireAdmin();
        discounts.adminDelete(id);
        return ResponseEntity.ok(Map.of("ok", true));
    }
}
