package com.rayler.product;

import com.rayler.domain.product.Product;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.product.ProductStoryPage;
import com.rayler.domain.product.ProductStoryPageRepository;
import com.rayler.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Product story pages: the public, Intel-style pitch space for each product.
 * Admin-writable (draft/published), rendered on the storefront product page
 * for everyone - no license required.
 */
@Service
public class ProductStoryService {

    private final ProductStoryPageRepository pages;
    private final ProductRepository products;

    public ProductStoryService(ProductStoryPageRepository pages, ProductRepository products) {
        this.pages = pages;
        this.products = products;
    }

    /** Published story for the storefront (404-free: null when absent). */
    @Transactional(readOnly = true)
    public Map<String, Object> publicStory(String productCode) {
        Product product = resolve(productCode);
        Optional<ProductStoryPage> page = pages.findByProductId(product.getId())
                .filter(p -> "published".equals(p.getStatus()));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("product_id", product.getCode());
        result.put("product_name", product.getDisplayName());
        result.put("has_story", page.isPresent());
        page.ifPresent(p -> {
            result.put("blocks_json", p.getBlocksJson());
            result.put("updated_at", p.getUpdatedAt() == null ? null : p.getUpdatedAt().toString());
        });
        return result;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> adminList() {
        return products.findByStatusOrderByDisplayNameAsc("active").stream().map(product -> {
            Optional<ProductStoryPage> page = pages.findByProductId(product.getId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("product_id", product.getCode());
            row.put("database_id", product.getId());
            row.put("product_name", product.getDisplayName());
            row.put("icon_url", product.getIconUrl());
            row.put("story_status", page.map(ProductStoryPage::getStatus).orElse("none"));
            row.put("has_story", page.isPresent());
            row.put("updated_at", page.map(p -> p.getUpdatedAt() == null ? null : p.getUpdatedAt().toString()).orElse(null));
            return row;
        }).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> adminGet(String productCode) {
        Product product = resolve(productCode);
        ProductStoryPage page = pages.findByProductId(product.getId()).orElse(null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("product_id", product.getCode());
        result.put("product_name", product.getDisplayName());
        result.put("status", page == null ? "none" : page.getStatus());
        result.put("blocks_json", page == null ? null : page.getBlocksJson());
        result.put("updated_at", page == null ? null : (page.getUpdatedAt() == null ? null : page.getUpdatedAt().toString()));
        return result;
    }

    @Transactional
    public Map<String, Object> adminSave(String productCode, Map<String, Object> body, Long adminId) {
        Product product = resolve(productCode);
        ProductStoryPage page = pages.findByProductId(product.getId())
                .orElseGet(() -> ProductStoryPage.builder().productId(product.getId()).build());
        Object blocks = body.get("blocks_json") != null ? body.get("blocks_json") : body.get("blocksJson");
        if (blocks != null) {
            String raw = String.valueOf(blocks);
            if (raw.length() > 250000) throw new IllegalArgumentException("story_blocks_too_large");
            try { new tools.jackson.databind.json.JsonMapper().readTree(raw); }
            catch (Exception invalid) { throw new IllegalArgumentException("story_blocks_invalid"); }
            page.setBlocksJson(raw);
        }
        String status = body.get("status") == null ? (page.getStatus() == null ? "draft" : page.getStatus())
                : String.valueOf(body.get("status")).trim().toLowerCase(Locale.ROOT);
        if (!List.of("draft", "published").contains(status)) throw new IllegalArgumentException("story_status_invalid");
        page.setStatus(status);
        page.setUpdatedBy(adminId);
        if ("published".equals(status) && page.getPublishedAt() == null) page.setPublishedAt(Instant.now());
        if (!"published".equals(status)) page.setPublishedAt(null);
        ProductStoryPage saved = pages.save(page);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("product_id", product.getCode());
        result.put("status", saved.getStatus());
        result.put("updated_at", saved.getUpdatedAt() == null ? null : saved.getUpdatedAt().toString());
        result.put("ok", true);
        return result;
    }

    private Product resolve(String code) {
        return products.findByCode(code).filter(p -> "active".equals(p.getStatus()))
                .orElseThrow(() -> new NotFoundException("product_not_found"));
    }
}
