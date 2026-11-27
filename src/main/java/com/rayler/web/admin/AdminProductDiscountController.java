package com.rayler.web.admin;

import com.rayler.payment.ProductDiscountService;
import com.rayler.security.CurrentUser;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/v1/admin/product-discounts")
@MiraAuthorize(roles = {"admin", "superuser"})
public class AdminProductDiscountController {
    private final ProductDiscountService service;
    private final CurrentUser current;
    public AdminProductDiscountController(ProductDiscountService service, CurrentUser current) { this.service = service; this.current = current; }
    @GetMapping public Map<String,Object> list() { current.requireAdmin(); return service.adminList(); }
    @PostMapping public Map<String,Object> create(@RequestBody Map<String,Object> body) { return service.adminCreate(body, current.requireAdmin().getUserId()); }
    @PutMapping("/{id}") public Map<String,Object> update(@PathVariable Long id, @RequestBody Map<String,Object> body) { current.requireAdmin(); return service.adminUpdate(id, body, current.requireAdmin().getUserId()); }
    @PatchMapping("/{id}") public Map<String,Object> toggle(@PathVariable Long id, @RequestBody Map<String,Object> body) { current.requireAdmin(); return service.toggle(id, Boolean.parseBoolean(String.valueOf(body.getOrDefault("active", true)))); }
    @DeleteMapping("/{id}") public Map<String,Object> delete(@PathVariable Long id) { current.requireAdmin(); service.delete(id); return Map.of("ok", true); }
}
