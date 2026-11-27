package com.rayler.review;

import com.rayler.security.CurrentUser;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class ProductReviewController {
    private final ProductReviewService service;
    private final CurrentUser current;

    public ProductReviewController(ProductReviewService service, CurrentUser current) {
        this.service = service;
        this.current = current;
    }

    @GetMapping("/v1/products/{code}/reviews")
    public Map<String, Object> list(@PathVariable String code, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
        return service.list(code, page, size);
    }

    @GetMapping("/v1/admin/reviews") public Map<String,Object> adminList(
            @RequestParam(required=false) String status,
            @RequestParam(required=false) String product,
            @RequestParam(required=false) String q,
            @RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="50") int size){
        current.requireAdmin();
        return service.adminList(status, product, q, page, size);
    }

    @PostMapping("/v1/products/{code}/reviews")
    public Map<String, Object> create(@PathVariable String code, @RequestBody Map<String, Object> b) {
        var u = current.requireUser();
        return service.create(code, u.getUserId(), b, u.isAdmin() || u.isSuperAdmin() || u.isOwner());
    }

    @PatchMapping("/v1/reviews/{reviewId}")
    public Map<String, Object> update(@PathVariable String reviewId, @RequestBody Map<String, Object> b) {
        var u = current.requireUser();
        return service.update(reviewId, u.getUserId(), b, u.isAdmin() || u.isSuperAdmin());
    }

    @DeleteMapping("/v1/reviews/{reviewId}")
    public void delete(@PathVariable String reviewId) {
        var u = current.requireUser();
        service.delete(reviewId, u.getUserId(), u.isAdmin() || u.isSuperAdmin());
    }


}
