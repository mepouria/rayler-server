package com.rayler.web.admin;

import com.rayler.product.ProductService;
import com.rayler.admin.AdminAuditService;
import com.rayler.security.CurrentUser;
import com.rayler.util.BaseResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Python-compatible global admin plan routes. Product identifiers may be either code or numeric DB id. */
@RestController
@RequestMapping("/v1/admin/plans")
public class AdminPlanController {
    private final ProductService products;
    private final CurrentUser currentUser;
    private final AdminAuditService audit;

    public AdminPlanController(ProductService products, CurrentUser currentUser, AdminAuditService audit) {
        this.products = products;
        this.currentUser = currentUser;
        this.audit = audit;
    }

    @PostMapping
    public Object create(@RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        Object created = products.adminCreatePlanByCode(body);
        audit.record(admin.getExternalId(), "plan_created", "plan", String.valueOf(body.getOrDefault("plan_key", "")), Map.of("product_id", String.valueOf(body.getOrDefault("product_id", ""))));
        return created;
    }

    @GetMapping
    public Object list(@RequestParam(required = false, name = "product_id") String productId,
                                  @RequestParam(required = false, name = "productId") String productIdCamel,
                                  @RequestParam(defaultValue = "false", name = "active_only") boolean activeOnly) {
        currentUser.requireAdmin();
        return products.adminListPlans(productId == null ? productIdCamel : productId, activeOnly);
    }

    @PatchMapping("/{planId}")
    public Object update(@PathVariable("planId") String planId, @RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin();
        Object updated = products.adminUpdatePlan(planId, body);
        audit.record(admin.getExternalId(), "plan_updated", "plan", planId, Map.of("fields", String.join(",", body.keySet())));
        return updated;
    }

    /** Deletes a plan. Blocked while licenses still reference it (delete/archive those first). */
    @DeleteMapping("/{planId}")
    public Object delete(@PathVariable("planId") String planId) {
        var admin = currentUser.requireAdmin();
        Object deleted = products.adminDeletePlan(planId);
        audit.record(admin.getExternalId(), "plan_deleted", "plan", planId, Map.of());
        return deleted;
    }
}
