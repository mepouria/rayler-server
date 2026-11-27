package com.rayler.tutorial;

import com.rayler.domain.license.License;
import com.rayler.domain.license.LicenseMemberRepository;
import com.rayler.domain.license.LicenseRepository;
import com.rayler.domain.product.Product;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.tutorial.ProductLearningPage;
import com.rayler.domain.tutorial.ProductLearningPageRepository;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.NotFoundException;
import com.rayler.media.MediaStorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.*;

/**
 * Product learning pages (the redesigned tutorial system). Each product can
 * have one rich learning page built with the same editor as Intel posts;
 * it is only served to customers holding an active license for the product.
 */
@Service
public class LearningPageService {
    private final ProductLearningPageRepository pages;
    private final ProductRepository products;
    private final LicenseRepository licenses;
    private final LicenseMemberRepository members;
    private final MediaStorageService media;

    public LearningPageService(ProductLearningPageRepository pages, ProductRepository products,
                               LicenseRepository licenses, LicenseMemberRepository members,
                               MediaStorageService media) {
        this.pages = pages; this.products = products; this.licenses = licenses;
        this.members = members; this.media = media;
    }

    // ------------------------------------------------------------------
    // User surface
    // ------------------------------------------------------------------

    /** Products the user is entitled to learn about, with learning page availability. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> entitledProducts(Long userId) {
        Set<Long> entitled = new LinkedHashSet<>();
        for (License license : licenses.findByOwnerUserIdOrderByCreatedAtDesc(userId)) {
            if (isValidLearningLicense(license)) entitled.add(license.getProductId());
        }
        for (var member : members.findByUserId(userId)) {
            if (!"active".equals(member.getStatus())) continue;
            licenses.findById(member.getLicenseId()).filter(this::isValidLearningLicense)
                    .ifPresent(license -> entitled.add(license.getProductId()));
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (Long productId : entitled) {
            products.findById(productId).ifPresent(product -> {
                Optional<ProductLearningPage> page = pages.findByProductId(productId);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("product_id", product.getCode());
                row.put("product_name", product.getDisplayName());
                row.put("icon_url", product.getIconUrl());
                row.put("banner_url", product.getBannerUrl());
                row.put("has_learning_page", page.isPresent() && "published".equals(page.get().getStatus()));
                row.put("learning_status", page.map(ProductLearningPage::getStatus).orElse("none"));
                row.put("updated_at", page.map(p -> p.getUpdatedAt() == null ? null : p.getUpdatedAt().toString()).orElse(null));
                items.add(row);
            });
        }
        items.sort(Comparator.comparing(row -> String.valueOf(row.get("product_name")), String.CASE_INSENSITIVE_ORDER));
        return items;
    }

    /** Published learning page for a product — requires an active license. */
    @Transactional(readOnly = true)
    public Map<String, Object> learningPage(Long userId, String productCode) {
        Product product = resolveProduct(productCode);
        if (!hasActiveLicense(userId, product.getId())) throw new ForbiddenException("learning_license_required");
        ProductLearningPage page = pages.findByProductId(product.getId())
                .filter(p -> "published".equals(p.getStatus()))
                .orElseThrow(() -> new NotFoundException("learning_page_not_found"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("product_id", product.getCode());
        result.put("product_name", product.getDisplayName());
        result.put("icon_url", product.getIconUrl());
        result.put("status", page.getStatus());
        result.put("blocks_json", page.getBlocksJson());
        result.put("updated_at", page.getUpdatedAt() == null ? null : page.getUpdatedAt().toString());
        return result;
    }

    // ------------------------------------------------------------------
    // Admin surface
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<Map<String, Object>> adminList() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Product product : products.findByStatusOrderByDisplayNameAsc("active")) {
            Optional<ProductLearningPage> page = pages.findByProductId(product.getId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("product_id", product.getCode());
            row.put("database_id", product.getId());
            row.put("product_name", product.getDisplayName());
            row.put("icon_url", product.getIconUrl());
            row.put("learning_status", page.map(ProductLearningPage::getStatus).orElse("none"));
            row.put("has_learning_page", page.isPresent());
            row.put("updated_at", page.map(p -> p.getUpdatedAt() == null ? null : p.getUpdatedAt().toString()).orElse(null));
            items.add(row);
        }
        return items;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> adminGet(String productCode) {
        Product product = resolveProduct(productCode);
        ProductLearningPage page = pages.findByProductId(product.getId()).orElse(null);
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
        Product product = resolveProduct(productCode);
        ProductLearningPage page = pages.findByProductId(product.getId())
                .orElseGet(() -> ProductLearningPage.builder().productId(product.getId()).build());
        Object blocks = body.get("blocks_json") != null ? body.get("blocks_json") : body.get("blocksJson");
        if (blocks != null) {
            String raw = String.valueOf(blocks);
            if (raw.length() > 250000) throw new IllegalArgumentException("learning_blocks_too_large");
            try { new tools.jackson.databind.json.JsonMapper().readTree(raw); }
            catch (Exception invalid) { throw new IllegalArgumentException("learning_blocks_invalid"); }
            page.setBlocksJson(raw);
        }
        String status = body.get("status") == null ? (page.getStatus() == null ? "draft" : page.getStatus())
                : String.valueOf(body.get("status")).trim().toLowerCase(Locale.ROOT);
        if (!List.of("draft", "published").contains(status)) throw new IllegalArgumentException("learning_status_invalid");
        page.setStatus(status);
        page.setUpdatedBy(adminId);
        if ("published".equals(status) && page.getPublishedAt() == null) page.setPublishedAt(Instant.now());
        if (!"published".equals(status)) page.setPublishedAt(null);
        ProductLearningPage saved = pages.save(page);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("product_id", product.getCode());
        result.put("status", saved.getStatus());
        result.put("updated_at", saved.getUpdatedAt() == null ? null : saved.getUpdatedAt().toString());
        result.put("ok", true);
        return result;
    }

    /** Media upload for learning pages (same policy as Intel media: PNG/JPEG + MP4/WebM). */
    public Map<String, Object> uploadMedia(MultipartFile file, Long adminId) {
        String url = media.storeIntelMedia(file);
        return Map.of("url", url);
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private Product resolveProduct(String code) {
        return products.findByCode(code).filter(p -> "active".equals(p.getStatus()))
                .orElseThrow(() -> new NotFoundException("product_not_found"));
    }

    private boolean hasActiveLicense(Long userId, Long productId) {
        for (License license : licenses.findByOwnerUserIdAndProductId(userId, productId)) {
            if (isValidLearningLicense(license)) return true;
        }
        for (var member : members.findByUserId(userId)) {
            if (!"active".equals(member.getStatus())) continue;
            Optional<License> license = licenses.findById(member.getLicenseId());
            if (license.isPresent() && isValidLearningLicense(license.get()) && license.get().getProductId().equals(productId)) return true;
        }
        return false;
    }

    /** A license grants learning access while active/suspended-but-paid and not expired. */
    private boolean isValidLearningLicense(License license) {
        if (!List.of("active", "suspended").contains(license.getStatus())) return false;
        return license.getExpiresAt() == null || license.getExpiresAt().isAfter(Instant.now());
    }
}
