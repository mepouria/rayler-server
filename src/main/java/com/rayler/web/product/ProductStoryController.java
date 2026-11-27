package com.rayler.web.product;

import com.rayler.product.ProductStoryService;
import com.rayler.security.CurrentUser;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Product story pages (public marketing content per product).
 *
 * Public:
 *   GET /v1/products/{code}/story   - published story (no license required)
 *
 * Admin (permission section: products):
 *   GET  /v1/admin/products/{code}/story
 *   PUT  /v1/admin/products/{code}/story
 *   GET  /v1/admin/product-stories  - status list for the admin picker
 */
@RestController
public class ProductStoryController {

    private final ProductStoryService stories;
    private final CurrentUser current;

    public ProductStoryController(ProductStoryService stories, CurrentUser current) {
        this.stories = stories;
        this.current = current;
    }

    @GetMapping("/v1/products/{code}/story")
    public Map<String, Object> publicStory(@PathVariable String code) {
        return stories.publicStory(code);
    }

    @GetMapping("/v1/admin/product-stories")
    public List<Map<String, Object>> adminList() {
        current.requireAdmin();
        return stories.adminList();
    }

    @GetMapping("/v1/admin/products/{code}/story")
    public Map<String, Object> adminGet(@PathVariable String code) {
        current.requireAdmin();
        return stories.adminGet(code);
    }

    @PutMapping("/v1/admin/products/{code}/story")
    public Map<String, Object> adminSave(@PathVariable String code, @RequestBody Map<String, Object> body) {
        var admin = current.requireAdmin();
        return stories.adminSave(code, body, admin.getUserId());
    }
}
