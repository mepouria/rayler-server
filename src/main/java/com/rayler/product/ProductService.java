package com.rayler.product;

import com.rayler.domain.product.Plan;
import com.rayler.domain.product.PlanRepository;
import com.rayler.domain.product.ProductDeveloper;
import com.rayler.domain.product.ProductDeveloperRepository;
import com.rayler.domain.product.ProductRelease;
import com.rayler.domain.product.ProductReleaseRepository;
import com.rayler.domain.license.License;
import com.rayler.domain.license.LicenseRepository;
import com.rayler.domain.license.LicenseMemberRepository;
import com.rayler.domain.license.TrialClaimRepository;
import com.rayler.domain.payment.OrderItemRepository;
import com.rayler.domain.review.ProductReviewRepository;
import com.rayler.domain.cart.CartItemRepository;
import com.rayler.domain.product.Product;
import com.rayler.domain.tutorial.ProductTutorialVideoRepository;
import com.rayler.domain.product.ProductLiveSessionRepository;
import com.rayler.domain.launcher.LauncherLiveSessionRepository;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.product.GameCategory;
import com.rayler.domain.product.GameCategoryRepository;
import com.rayler.exception.ConflictException;
import com.rayler.exception.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.ArrayList;
import java.time.Instant;
import com.rayler.payment.ProductDiscountService;

@Service
public class ProductService {

    private final ProductRepository products;
    private final PlanRepository plans;
    private final ProductReleaseRepository releases;
    private final LicenseRepository licenses;
    private final LicenseMemberRepository members;
    private final GameCategoryRepository categories;
    private final OrderItemRepository orderItems;
    private final TrialClaimRepository trialClaims;
    private final ProductReviewRepository productReviews;
    private final CartItemRepository cartItems;
    private final ProductLiveSessionRepository liveSessions;
    private final LauncherLiveSessionRepository launcherLiveSessions;
    private final ProductDiscountService productDiscounts;
    private final ProductTutorialVideoRepository tutorialVideos;
    private final com.rayler.domain.tutorial.ProductLearningPageRepository learningPages;
    private final ProductDeveloperRepository developers;
    private final com.rayler.domain.user.UserRepository users;

    public ProductService(ProductRepository products, PlanRepository plans,
                          ProductReleaseRepository releases, LicenseRepository licenses,
                          LicenseMemberRepository members, GameCategoryRepository categories, OrderItemRepository orderItems, TrialClaimRepository trialClaims,
                          ProductReviewRepository productReviews, CartItemRepository cartItems,
                          ProductLiveSessionRepository liveSessions, LauncherLiveSessionRepository launcherLiveSessions,
                          ProductDiscountService productDiscounts, ProductTutorialVideoRepository tutorialVideos,
                          com.rayler.domain.tutorial.ProductLearningPageRepository learningPages,
                          ProductDeveloperRepository developers, com.rayler.domain.user.UserRepository users) {
        this.products = products;
        this.plans = plans;
        this.releases = releases;
        this.licenses = licenses;
        this.members = members;
        this.categories = categories;
        this.orderItems = orderItems;
        this.trialClaims = trialClaims;
        this.productReviews = productReviews;
        this.cartItems = cartItems;
        this.liveSessions = liveSessions;
        this.launcherLiveSessions = launcherLiveSessions;
        this.productDiscounts = productDiscounts;
        this.tutorialVideos = tutorialVideos;
        this.learningPages = learningPages;
        this.developers = developers;
        this.users = users;
    }

    public List<Map<String, Object>> listPublic(Long userId) {
        return products.findByStatusOrderByDisplayNameAsc("active").stream()
                .map(p -> publicProductItem(p, userId))
                .toList();
    }

    /**
     * Server-side searchable, paginated public catalogue.
     * q: free text over name/code/description - categoryId: game filter -
     * sort: name|newest - page/size: pagination (all handled in the backend).
     */
    public Map<String, Object> searchPublic(String q, Long categoryId, String sort, int page, int size, Long userId) {
        var sortSpec = "newest".equalsIgnoreCase(sort)
                ? Sort.by(Sort.Direction.DESC, "createdAt")
                : Sort.by(Sort.Direction.ASC, "displayName");
        Page<Product> result = products.searchProducts(
                trimQuery(q),
                "active",
                categoryId,
                PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)), sortSpec));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", result.getContent().stream().map(p -> publicProductItem(p, userId)).toList());
        body.put("total", result.getTotalElements());
        body.put("page", result.getNumber());
        body.put("size", result.getSize());
        return body;
    }

    private Map<String,Object> publicProductItem(Product p, Long userId) {
        ProductRelease latest = releases.findFirstByProductIdAndStatusAndChannelOrderByPublishedAtDesc(
                p.getId(), "published", "stable").orElse(null);
        Map<String,Object> m = new LinkedHashMap<>();
        m.put("id", p.getCode()); m.put("database_id", p.getId()); m.put("product_id", p.getCode()); m.put("display_name", p.getDisplayName());
        m.put("description", p.getDescription());
        m.put("icon_url", p.getIconUrl());
        m.put("banner_url", p.getBannerUrl());
        m.put("category_id", p.getCategoryId());
        m.put("category", p.getCategoryId() == null ? null : categories.findById(p.getCategoryId()).map(this::categorySummary).orElse(null));
        m.put("latest_version", latest == null ? null : latest.getReleaseVersion());
        m.put("has_access", false);
        List<Plan> publicPlans = plans.findByProductIdAndPublicPlanTrueAndActiveTrueOrderBySortOrderAscIdAsc(p.getId());
        if (!publicPlans.isEmpty()) {
            long minPrice = publicPlans.stream().mapToLong(Plan::getPriceAmount).min().orElse(0L);
            Map<String,Object> sale = productDiscounts.publicSummary(p.getCode(), minPrice, userId);
            m.put("min_price", minPrice);
            m.put("sale_price_from", sale.get("sale_price"));
            m.put("on_sale", sale.get("on_sale"));
            m.put("discount_percent", sale.get("discount_percent"));
            m.put("discount_note", sale.get("discount_note"));
            m.put("discount_name", sale.get("discount_name"));
        }
        return m;
    }

    public Map<String, Object> getPublicByCode(String code, Long userId) {
        Product product = products.findByCode(code)
                .filter(p -> "active".equals(p.getStatus()))
                .orElseThrow(() -> new NotFoundException("product_not_found"));
        Map<String, Object> body = productDetail(product);
        body.put("developers", developersMap(product.getId()));
        learningPages.findByProductId(product.getId()).ifPresent(page -> {
            body.put("has_learning_page", "published".equals(page.getStatus()));
            body.put("learning_status", page.getStatus());
        });
        body.put("plans", plans.findByProductIdAndPublicPlanTrueAndActiveTrueOrderBySortOrderAscIdAsc(product.getId())
                .stream().map(plan -> {
                    Map<String,Object> item = planMap(plan);
                    item.put("maxCartQuantity", plan.getMaxCartQuantity());
                    item.putAll(productDiscounts.publicSummary(product.getCode(), plan.getPriceAmount(), userId));
                    return item;
                }).toList());
        return body;
    }

    /** Admin catalogue: server-side search, filters and pagination. */
    public Map<String, Object> adminList(boolean includeArchived, String q, String status,
                                         Long categoryId, int page, int size) {
        String effectiveStatus = status == null || status.isBlank()
                ? (includeArchived ? null : "active")
                : status.trim();
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)),
                Sort.by(Sort.Direction.ASC, "displayName"));
        // A purged product is a tiny historical tombstone, not an archived product.
        // Never expose it in either the active list or the admin archive view.
        Page<Product> result;
        if ("purged".equalsIgnoreCase(status)) {
            result = Page.empty(pageable);
        } else if (includeArchived && (status == null || status.isBlank())) {
            result = products.searchProductsInStatuses(trimQuery(q), List.of("active", "deleted"), categoryId, pageable);
        } else {
            result = products.searchProducts(trimQuery(q), effectiveStatus, categoryId, pageable);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        Map<Long, Long> liveCounts = currentLiveCounts();
        body.put("items", result.getContent().stream().map(product -> {
            Map<String, Object> item = productDetail(product);
            item.put("online_users", liveCounts.getOrDefault(product.getId(), 0L));
            return item;
        }).toList());
        body.put("total", result.getTotalElements());
        body.put("page", result.getNumber());
        body.put("size", result.getSize());
        return body;
    }

    private static String trimQuery(String q) {
        return q == null || q.isBlank() ? null : q.trim();
    }

    @Transactional
    public Map<String, Object> adminCreate(String code, String displayName, String description) {
        return adminCreate(code, displayName, description, null);
    }

    @Transactional
    public Map<String, Object> adminCreate(String code, String displayName, String description, String iconUrl) {
        return adminCreate(code, displayName, description, iconUrl, null);
    }

    @Transactional
    public Map<String, Object> adminCreate(String code, String displayName, String description, String iconUrl, Long categoryId) {
        if (code == null || !code.matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalArgumentException("invalid_product_code");
        if (displayName == null || displayName.isBlank() || displayName.length() > 128) throw new IllegalArgumentException("invalid_product_display_name");
        if (description != null && description.length() > 20) throw new IllegalArgumentException("product_description_too_long");
        if (products.existsByCode(code)) {
            throw new ConflictException("product_code_exists");
        }
        Product p = products.save(Product.builder()
                .code(code)
                .displayName(displayName)
                .description(description)
                .iconUrl(validateMediaUrl(iconUrl))
                .categoryId(validateCategory(categoryId))
                .status("active")
                .build());
        return productDetail(p);
    }

    @Transactional
    public Map<String, Object> adminUpdate(Long id, String displayName, String description, String status) {
        return adminUpdate(id, displayName, description, status, null, false);
    }

    @Transactional
    public Map<String, Object> adminUpdate(Long id, String displayName, String description,
                                           String status, String iconUrl, boolean iconUrlProvided) {
        Product p = products.findById(id).orElseThrow(() -> new NotFoundException("product_not_found"));
        if ("purged".equalsIgnoreCase(p.getStatus())) throw new ConflictException("purged_product_cannot_be_modified");
        if (displayName != null) {
            if (displayName.isBlank() || displayName.length() > 128) throw new IllegalArgumentException("invalid_product_display_name");
            p.setDisplayName(displayName);
        }
        if (description != null) {
            if (description.length() > 20) throw new IllegalArgumentException("product_description_too_long");
            p.setDescription(description);
        }
        if (status != null && !status.isBlank()) {
            if (!List.of("active", "deleted").contains(status)) throw new IllegalArgumentException("invalid_product_status");
            p.setStatus(status);
        }
        if (iconUrlProvided) p.setIconUrl(validateMediaUrl(iconUrl));
        return productDetail(products.save(p));
    }

    @Transactional
    public Map<String,Object> adminUpdateIcon(String identifier, String iconPath) {
        Product p = requireNonPurgedProduct(identifier);
        p.setIconUrl(validateMediaUrl(iconPath));
        return productDetail(products.save(p));
    }

    @Transactional
    public Map<String,Object> adminUpdateBanner(String identifier, String bannerPath) {
        Product p = requireNonPurgedProduct(identifier);
        p.setBannerUrl(validateBannerUrl(bannerPath));
        return productDetail(products.save(p));
    }

    /** Banners are either an uploaded /media/*.png or a "catalog:<key>" preset. */
    private static String validateBannerUrl(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();
        if (trimmed.startsWith("catalog:")) {
            String key = trimmed.substring("catalog:".length());
            if (com.rayler.gamification.ArenaService.BANNERS.containsKey(key)) return trimmed;
            throw new IllegalArgumentException("banner_catalog_key_invalid");
        }
        return validateMediaUrl(trimmed);
    }

    @Transactional
    public Map<String,Object> adminRemoveBanner(String identifier) {
        Product p = requireNonPurgedProduct(identifier);
        p.setBannerUrl(null);
        return productDetail(products.save(p));
    }

    @Transactional
    public Map<String,Object> adminSetCategory(String identifier, Long categoryId) {
        Product p = requireNonPurgedProduct(identifier);
        p.setCategoryId(validateCategory(categoryId));
        return productDetail(products.save(p));
    }

    /**
     * Admin sets which features a TRIAL license of this product grants.
     * Accepts a JSON array string, a list, or a comma-separated string.
     * Empty / null = full access during the trial.
     */
    @Transactional
    public Map<String, Object> adminSetTrialFeatures(String identifier, Object value) {
        Product p = requireNonPurgedProduct(identifier);
        Object normalized = value;
        if (normalized instanceof String s && s.isBlank()) {
            normalized = java.util.List.of();
        } else if (normalized instanceof String s && !s.trim().startsWith("[")) {
            normalized = java.util.Arrays.stream(s.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
        }
        p.setTrialFeaturesJson(featuresJson(normalized));
        return productDetail(products.save(p));
    }

    private Long validateCategory(Long categoryId) {
        if (categoryId == null) return null;
        categories.findById(categoryId).filter(GameCategory::isActive).orElseThrow(() -> new NotFoundException("category_not_found"));
        return categoryId;
    }

    private static String validateMediaUrl(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();
        if (trimmed.matches("/media/[a-zA-Z0-9_-]{1,100}\\.png")) return trimmed;
        throw new IllegalArgumentException("product_icon_must_be_uploaded");
    }

    @Transactional
    public Map<String, Object> adminCreatePlan(Long productId, Map<String, Object> body) {
        Product product = products.findById(productId).orElseThrow(() -> new NotFoundException("product_not_found"));
        if (!"active".equalsIgnoreCase(product.getStatus())) throw new ConflictException("product_not_active");
        String planKey = String.valueOf(body.get("planKey"));
        if (plans.findByProductIdAndPlanKey(productId, planKey).isPresent()) {
            throw new ConflictException("plan_key_exists");
        }
        Plan plan = Plan.builder()
                .productId(productId)
                .planKey(planKey)
                .displayName(String.valueOf(body.getOrDefault("displayName", planKey)))
                .durationSeconds(body.get("durationSeconds") == null ? null : ((Number) body.get("durationSeconds")).longValue())
                .seatQuantity(body.get("seatQuantity") == null ? 1 : ((Number) body.get("seatQuantity")).intValue())
                .maxHwid(body.get("maxHwid") == null ? 1 : ((Number) body.get("maxHwid")).intValue())
                .maxCartQuantity(Math.max(0, Math.min(100, intValue(body, 0, "max_cart_quantity", "maxCartQuantity"))))
                .priceAmount(body.get("priceAmount") == null ? 0L : ((Number) body.get("priceAmount")).longValue())
                .currency(String.valueOf(body.getOrDefault("currency", "IRR")))
                .featuresJson(String.valueOf(body.getOrDefault("featuresJson", "[]")))
                .publicPlan(body.get("publicPlan") == null || Boolean.parseBoolean(String.valueOf(body.get("publicPlan"))))
                .active(body.get("active") == null || Boolean.parseBoolean(String.valueOf(body.get("active"))))
                .sortOrder(body.get("sortOrder") == null ? 0 : ((Number) body.get("sortOrder")).intValue())
                .build();
        return planMap(plans.save(plan));
    }

    public List<Map<String, Object>> adminPlans(Long productId) {
        products.findById(productId).orElseThrow(() -> new NotFoundException("product_not_found"));
        return plans.findByProductIdOrderBySortOrderAscIdAsc(productId).stream().map(this::planMap).toList();
    }

    /** Python-compatible account product catalogue (ownership or active membership). */
    public List<Map<String, Object>> mine(Long userId) {
        Set<Long> accessible = new HashSet<>();
        licenses.findByOwnerUserIdAndStatus(userId, "active").stream()
                .filter(this::notExpired).map(License::getProductId).forEach(accessible::add);
        members.findByUserIdAndStatus(userId, "active").stream()
                .map(m -> licenses.findById(m.getLicenseId()).orElse(null))
                .filter(java.util.Objects::nonNull).filter(l -> "active".equals(l.getStatus()))
                .filter(this::notExpired).map(License::getProductId).forEach(accessible::add);

        return products.findByStatusOrderByDisplayNameAsc("active").stream().map(product -> {
            ProductRelease latest = releases.findFirstByProductIdAndStatusAndChannelOrderByPublishedAtDesc(
                    product.getId(), "published", "stable").orElse(null);
            Map<String, Object> item = new LinkedHashMap<>();
            // Public API id remains the stable product code, as in the Python service.
            item.put("id", product.getCode());
            item.put("database_id", product.getId());
            item.put("product_id", product.getCode());
            item.put("display_name", product.getDisplayName());
            item.put("description", product.getDescription());
            item.put("icon_url", product.getIconUrl());
            item.put("banner_url", product.getBannerUrl());
            item.put("category_id", product.getCategoryId());
            item.put("category", product.getCategoryId() == null ? null : categories.findById(product.getCategoryId()).map(this::categorySummary).orElse(null));
            item.put("latest_version", latest == null ? null : latest.getReleaseVersion());
            item.put("has_access", accessible.contains(product.getId()));
            return item;
        }).toList();
    }

    /** List published/deprecated releases for a public product code or numeric id. */
    public List<Map<String, Object>> publicReleases(String productIdentifier, String channel) {
        Product product = resolveProduct(productIdentifier);
        if (!"__launcher__".equals(product.getCode()) && !"active".equals(product.getStatus())) {
            throw new NotFoundException("product_not_found");
        }
        String selectedChannel = channel == null || channel.isBlank() ? "stable" : channel;
        if (!selectedChannel.matches("[A-Za-z0-9_-]{1,16}")) {
            throw new IllegalArgumentException("invalid_channel");
        }
        return releases.findByProductIdAndStatusInAndChannelOrderByPublishedAtDesc(
                        product.getId(), List.of("published", "deprecated"), selectedChannel)
                .stream().map(this::releaseMap).toList();
    }

    private Product requireNonPurgedProduct(String identifier) {
        Product product = resolveProduct(identifier);
        if ("purged".equalsIgnoreCase(product.getStatus())) throw new ConflictException("purged_product_cannot_be_modified");
        return product;
    }

    public Product resolveProduct(String identifier) {
        if (identifier == null || identifier.isBlank()) throw new NotFoundException("product_not_found");
        try {
            long id = Long.parseLong(identifier);
            var byId = products.findById(id);
            if (byId.isPresent()) return byId.get();
        } catch (NumberFormatException ignored) { }
        if ("__launcher__".equals(identifier)) {
            return products.findByCode(identifier).orElseGet(() -> products.save(Product.builder()
                    .code("__launcher__").displayName("Rayler Launcher").description("Internal launcher update channel").status("internal").build()));
        }
        return products.findByCode(identifier).orElseThrow(() -> new NotFoundException("product_not_found"));
    }

    public Map<String, Object> adminGet(String identifier) {
        Map<String, Object> body = productDetail(resolveProduct(identifier));
        Object productId = body.get("database_id");
        if (productId instanceof Number number) {
            body.put("developers", developersMap(number.longValue()));
        }
        return body;
    }

    /**
     * Replace the developer credit list of a product. Accepts a list where each
     * entry is either a map ({username: "handle", name: "optional label"}) for a
     * linked Rayler account, or ({name: "Free text"}) / a plain string for a
     * credit without an account. Unknown usernames are rejected so the admin
     * notices the typo instead of shipping a dead link.
     */
    @Transactional
    public Map<String, Object> adminSetDevelopers(String identifier, Object value) {
        Product p = requireNonPurgedProduct(identifier);
        List<Map<String, Object>> entries = normalizeDeveloperEntries(value);
        if (entries.size() > 20) throw new IllegalArgumentException("product_developers_limit");
        developers.deleteByProductId(p.getId());
        int order = 0;
        for (Map<String, Object> entry : entries) {
            String username = entry.get("username") == null ? null : String.valueOf(entry.get("username")).trim();
            String label = entry.get("name") == null ? "" : String.valueOf(entry.get("name")).trim();
            if (username == null || username.isEmpty()) {
                if (label.isEmpty()) continue;
                developers.save(ProductDeveloper.builder()
                        .productId(p.getId()).userId(null).username(null)
                        .name(label.length() > 96 ? label.substring(0, 96) : label)
                        .sortOrder(order++).createdAt(Instant.now()).build());
                continue;
            }
            var user = users.findByUsername(username)
                    .orElseThrow(() -> new NotFoundException("product_developer_account_not_found"));
            String displayName = label.isEmpty()
                    ? (user.getDisplayName() == null || user.getDisplayName().isBlank() ? user.getUsername() : user.getDisplayName())
                    : label;
            developers.save(ProductDeveloper.builder()
                    .productId(p.getId()).userId(user.getUserId()).username(user.getUsername())
                    .name(displayName.length() > 96 ? displayName.substring(0, 96) : displayName)
                    .sortOrder(order++).createdAt(Instant.now()).build());
        }
        return adminGet(p.getCode());
    }

    /** Developer credits as consumed by the storefront: account-linked entries
     *  carry the username for a profile link, free-text ones are plain labels. */
    private List<Map<String, Object>> developersMap(Long productId) {
        return developers.findByProductIdOrderBySortOrderAscIdAsc(productId).stream()
                .map(d -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", d.getName());
                    m.put("username", d.getUsername());
                    m.put("has_account", d.getUserId() != null);
                    return m;
                }).toList();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> normalizeDeveloperEntries(Object value) {
        if (value == null) return List.of();
        List<?> raw;
        if (value instanceof String s) {
            if (s.isBlank()) return List.of();
            try { raw = new tools.jackson.databind.json.JsonMapper().readValue(s, List.class); }
            catch (Exception invalid) { throw new IllegalArgumentException("product_developers_invalid"); }
        } else if (value instanceof List<?> list) {
            raw = list;
        } else {
            throw new IllegalArgumentException("product_developers_invalid");
        }
        List<Map<String, Object>> entries = new ArrayList<>();
        for (Object item : raw) {
            if (item instanceof Map<?, ?> map) {
                entries.add(new LinkedHashMap<>((Map<String, Object>) map));
            } else if (item != null && !String.valueOf(item).isBlank()) {
                Map<String, Object> single = new LinkedHashMap<>();
                single.put("name", String.valueOf(item));
                entries.add(single);
            }
        }
        return entries;
    }

    @Transactional
    public Map<String, Object> adminSetStatus(String identifier, String status) {
        if (status == null || !List.of("active", "deleted").contains(status)) {
            throw new IllegalArgumentException("invalid_product_status");
        }
        Product product = resolveProduct(identifier);
        if ("purged".equalsIgnoreCase(product.getStatus())) throw new ConflictException("purged_product_cannot_be_restored");
        product.setStatus(status);
        return productDetail(products.save(product));
    }

    @Transactional
    public Map<String, Object> adminDelete(String identifier) {
        Product product = resolveProduct(identifier);
        if ("__launcher__".equals(product.getCode())) throw new ConflictException("system_product_cannot_be_deleted");
        if ("purged".equalsIgnoreCase(product.getStatus())) {
            return Map.of("ok", true, "product_id", product.getCode(), "action", "purged", "message", "product_already_purged");
        }
        List<Plan> productPlans = plans.findByProductIdOrderBySortOrderAscIdAsc(product.getId());
        List<Long> planIds = productPlans.stream().map(Plan::getId).toList();
        // Keep only a minimal tombstone if any historical or user-facing records refer
        // to this product. This removes it from the catalogue/archive without orphaning
        // orders, licenses, tutorial entitlements, cart history, or release downloads.
        boolean referenced = licenses.countByProductId(product.getId()) > 0
                || orderItems.countByProductId(product.getId()) > 0
                || !trialClaims.findByProductId(product.getId()).isEmpty()
                || productReviews.countByProductId(product.getId()) > 0
                || !releases.findByProductIdOrderByCreatedAtDesc(product.getId()).isEmpty()
                || !tutorialVideos.findByProductIdOrderBySortOrderAscCreatedAtAsc(product.getId()).isEmpty()
                || liveSessions.countByProductId(product.getId()) > 0
                || productDiscounts.hasActiveCampaignFor(product.getCode())
                || (!planIds.isEmpty() && cartItems.countByPlanIdIn(planIds) > 0);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true); result.put("product_id", product.getCode());
        if (referenced) {
            // Keep code and display name for order/license history; scrub public-facing
            // metadata and assets, and make every existing plan non-purchasable.
            product.setStatus("purged");
            product.setDescription(null);
            product.setIconUrl(null);
            product.setBannerUrl(null);
            product.setTrialFeaturesJson("[]");
            productPlans.forEach(plan -> { plan.setActive(false); plan.setPublicPlan(false); });
            plans.saveAll(productPlans);
            products.save(product);
            result.put("action", "purged");
            result.put("message", "product_purged_history_retained");
            return result;
        }
        releases.deleteAll(releases.findByProductIdOrderByCreatedAtDesc(product.getId()));
        plans.deleteAll(plans.findByProductIdOrderBySortOrderAscIdAsc(product.getId()));
        products.delete(product);
        result.put("action", "deleted");
        return result;
    }

    @Transactional
    public Map<String, Object> adminCreatePlanByCode(Map<String, Object> body) {
        String productIdentifier = firstString(body, "product_id", "productId");
        Product product = resolveProduct(productIdentifier);
        if (!"active".equals(product.getStatus())) throw new IllegalArgumentException("product_not_active");
        String key = firstString(body, "plan_key", "planKey");
        if (key == null || !key.matches("[A-Za-z0-9_-]{1,32}")) throw new IllegalArgumentException("invalid_plan_key");
        if (plans.findByProductIdAndPlanKey(product.getId(), key).isPresent()) throw new ConflictException("plan_exists");
        String name = firstString(body, "display_name", "displayName");
        String nameFa = firstString(body, "display_name_fa", "displayNameFa");
        String nameEn = firstString(body, "display_name_en", "displayNameEn");
        if ((name == null || name.isBlank()) && (nameFa == null || nameFa.isBlank()) && (nameEn == null || nameEn.isBlank())) throw new IllegalArgumentException("invalid_display_name");
        if (nameFa != null && nameFa.length() > 128 || nameEn != null && nameEn.length() > 128) throw new IllegalArgumentException("invalid_display_name");
        if (name == null || name.isBlank()) name = nameFa != null && !nameFa.isBlank() ? nameFa : nameEn;
        Long duration = longValue(body, "duration_seconds", "durationSeconds");
        if (duration != null && duration < 1) throw new IllegalArgumentException("invalid_duration_seconds");
        int seats = intValue(body, 1, "seat_quantity", "seatQuantity");
        if (seats < 1 || seats > 10) throw new IllegalArgumentException("invalid_seat_quantity");
        long price = longOrDefault(body, 0L, "price_amount", "priceAmount");
        if (price < 0) throw new IllegalArgumentException("invalid_price_amount");
        // The platform sells in Rial (IRR) only: Toman/USD/EUR are not supported anywhere.
        String currency = "IRR";
        Plan plan = Plan.builder().productId(product.getId()).planKey(key)
                .displayName(name).displayNameFa(nameFa).displayNameEn(nameEn).durationSeconds(duration)
                .seatQuantity(seats)
                .maxHwid(intValue(body, 1, "max_hwid", "maxHwid"))
                .maxCartQuantity(intValue(body, 0, "max_cart_quantity", "maxCartQuantity"))
                .priceAmount(price)
                .currency(currency)
                .featuresJson(featuresJson(body.getOrDefault("features", body.getOrDefault("featuresJson", "[]"))))
                .publicPlan(boolValue(body, true, "is_public", "publicPlan"))
                .active(boolValue(body, true, "is_active", "active"))
                .sortOrder(intValue(body, 0, "sort_order", "sortOrder"))
                .build();
        Map<String,Object> result = planMapSnake(plans.save(plan));
        result.put("ok", true); result.put("plan_id", plan.getExternalId()); result.put("database_id", plan.getId());
        return result;
    }

    public List<Map<String, Object>> adminListPlans(String productIdentifier, boolean activeOnly) {
        List<Plan> rows;
        if (productIdentifier == null || productIdentifier.isBlank()) rows = plans.findAll();
        else rows = plans.findByProductIdOrderBySortOrderAscIdAsc(resolveProduct(productIdentifier).getId());
        return rows.stream()
                .filter(p -> products.findById(p.getProductId()).map(product -> !"purged".equalsIgnoreCase(product.getStatus())).orElse(false))
                .filter(p -> !activeOnly || (p.isActive() && p.isPublicPlan()))
                .sorted(java.util.Comparator.comparingInt(Plan::getSortOrder).thenComparing(Plan::getPlanKey))
                .map(this::planMapSnake).toList();
    }

    @Transactional
    public Map<String, Object> adminDeletePlan(String planIdentifier) {
        Plan plan = resolvePlan(planIdentifier);
        Product parent = products.findById(plan.getProductId()).orElseThrow(() -> new NotFoundException("product_not_found"));
        if ("purged".equalsIgnoreCase(parent.getStatus())) throw new ConflictException("purged_product_history_is_read_only");
        long activeLicenses = licenses.countByPlanId(plan.getId());
        if (activeLicenses > 0) throw new ConflictException("plan_has_licenses");
        Map<String, Object> out = planMapSnake(plan);
        out.put("deleted", true);
        plans.delete(plan);
        return out;
    }

    @Transactional
    public Map<String, Object> adminUpdatePlan(String planIdentifier, Map<String, Object> body) {
        Plan plan = resolvePlan(planIdentifier);
        Product parent = products.findById(plan.getProductId()).orElseThrow(() -> new NotFoundException("product_not_found"));
        if ("purged".equalsIgnoreCase(parent.getStatus())) throw new ConflictException("purged_product_history_is_read_only");
        if (contains(body, "display_name", "displayName")) {
            String name = firstString(body, "display_name", "displayName");
            if (name == null || name.isBlank() || name.length() > 128) throw new IllegalArgumentException("invalid_display_name");
            plan.setDisplayName(name);
        }
        if (contains(body, "display_name_fa", "displayNameFa")) plan.setDisplayNameFa(firstString(body, "display_name_fa", "displayNameFa"));
        if (contains(body, "display_name_en", "displayNameEn")) plan.setDisplayNameEn(firstString(body, "display_name_en", "displayNameEn"));
        if (contains(body, "duration_seconds", "durationSeconds")) {
            Long duration = longValue(body, "duration_seconds", "durationSeconds");
            if (duration != null && duration < 1) throw new IllegalArgumentException("invalid_duration_seconds");
            plan.setDurationSeconds(duration);
        }
        if (contains(body, "seat_quantity", "seatQuantity")) {
            int seats = intValue(body, 1, "seat_quantity", "seatQuantity");
            if (seats < 1 || seats > 10) throw new IllegalArgumentException("invalid_seat_quantity");
            plan.setSeatQuantity(seats);
        }
        if (contains(body, "max_hwid", "maxHwid")) plan.setMaxHwid(intValue(body, 1, "max_hwid", "maxHwid"));
        if (contains(body, "max_cart_quantity", "maxCartQuantity")) {
            int limit = intValue(body, 0, "max_cart_quantity", "maxCartQuantity");
            if (limit < 0 || limit > 100) throw new IllegalArgumentException("invalid_max_cart_quantity");
            plan.setMaxCartQuantity(limit);
        }
        if (contains(body, "price_amount", "priceAmount")) {
            long price = longOrDefault(body, 0L, "price_amount", "priceAmount");
            if (price < 0) throw new IllegalArgumentException("invalid_price_amount");
            plan.setPriceAmount(price);
        }
        if (contains(body, "currency")) {
            // The platform sells in Rial (IRR) only.
            plan.setCurrency("IRR");
        }
        if (contains(body, "features", "featuresJson")) plan.setFeaturesJson(featuresJson(body.getOrDefault("features", body.get("featuresJson"))));
        if (contains(body, "is_public", "publicPlan")) plan.setPublicPlan(boolValue(body, true, "is_public", "publicPlan"));
        if (contains(body, "is_active", "active", "is_active")) plan.setActive(boolValue(body, true, "is_active", "active"));
        if (contains(body, "sort_order", "sortOrder")) plan.setSortOrder(intValue(body, 0, "sort_order", "sortOrder"));
        Map<String,Object> result = planMapSnake(plans.save(plan));
        result.put("ok", true); result.put("plan_id", plan.getExternalId()); result.put("database_id", plan.getId());
        return result;
    }

    @Transactional
    public Map<String, Object> adminUpdateReleaseStatus(String productIdentifier, String version, String newStatus) {
        return adminUpdateReleaseStatusById(productIdentifier, version, newStatus, "stable");
    }

    /** Channel-aware overload: the unique key is (product, version, channel). */
    public Map<String, Object> adminUpdateReleaseStatusById(String productIdentifier, String version, String newStatus, String channel) {
        if (!List.of("published", "deprecated", "withdrawn", "draft").contains(newStatus))
            throw new IllegalArgumentException("invalid_status");
        Product product = resolveProduct(productIdentifier);
        if ("purged".equalsIgnoreCase(product.getStatus())) throw new ConflictException("purged_product_history_is_read_only");
        java.util.List<ProductRelease> candidates =
                releases.findByProductIdAndReleaseVersion(product.getId(), version)
                        .map(java.util.List::of).orElse(java.util.List.of());
        if (candidates.size() > 1 && channel != null) {
            candidates = candidates.stream()
                    .filter(r -> channel.equals(r.getChannel()))
                    .toList();
        }
        if (candidates.isEmpty()) throw new NotFoundException("release_not_found");
        ProductRelease release = candidates.getFirst();
        String old = release.getStatus();
        release.setStatus(newStatus);
        if ("published".equals(newStatus) && release.getPublishedAt() == null) release.setPublishedAt(Instant.now());
        releases.save(release);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true); m.put("product_id", product.getCode()); m.put("version", version);
        m.put("old_status", old); m.put("new_status", newStatus);
        return m;
    }

    public List<Map<String, Object>> adminListReleases(String productIdentifier) {
        Product product = resolveProduct(productIdentifier);
        Map<String, Long> usage = "__launcher__".equals(product.getCode())
                ? launcherReleaseUsage()
                : releaseUsage(product.getId());
        return releases.findByProductIdOrderByCreatedAtDesc(product.getId()).stream()
                .map(r -> {
                    Map<String, Object> m = releaseMap(r);
                    Long active = usage.get(r.getReleaseVersion());
                    m.put("active_users", active == null ? 0L : active);
                    return m;
                }).toList();
    }

    /**
     * Distinct users whose actual product process pinged within the live window.
     * The launcher heartbeat is intentionally not used for this metric.
     */
    private Map<String, Long> releaseUsage(Long productId) {
        Map<String, Long> usage = new LinkedHashMap<>();
        for (Object[] row : liveSessions.countLiveUsersByProductAndVersion(productId, liveSince())) {
            String version = row[0] == null ? null : String.valueOf(row[0]);
            long count = row[1] == null ? 0L : ((Number) row[1]).longValue();
            if (version != null) usage.put(version, count);
        }
        return usage;
    }

    /** Live status grouped by release version for a single product's admin view. */
    public Map<String, Object> adminLiveUsage(String productIdentifier) {
        Product product = resolveProduct(productIdentifier);
        boolean launcher = "__launcher__".equals(product.getCode());
        List<Map<String, Object>> versions = launcher ? launcherLiveVersionItems() : liveVersionItems(product.getId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("product_id", product.getCode());
        result.put("display_name", product.getDisplayName());
        result.put("online_users", launcher ? launcherLiveSessions.countLiveUsers(liveSince()) : liveSessions.countLiveUsersByProduct(product.getId(), liveSince()));
        result.put("window_seconds", 45);
        List<Object[]> rawViewers = launcher ? launcherLiveSessions.findLiveViewers(liveSince()) : liveSessions.findLiveViewersByProduct(product.getId(), liveSince());
        List<Map<String,Object>> viewers = rawViewers.stream().map(this::liveViewerMap).toList();
        result.put("viewers", viewers);
        for (Map<String,Object> version : versions) {
            String versionName = String.valueOf(version.get("version"));
            version.put("viewers", viewers.stream().filter(v -> versionName.equals(v.get("version"))).toList());
        }
        result.put("versions", versions);
        return result;
    }

    /**
     * Returns the identities of users currently running a product or launcher.
     *
     * @param productIdentifier product code or "__launcher__"
     * @param version optional release version filter
     */
    public List<Map<String, Object>> adminLiveUsers(
            String productIdentifier,
            String version
    ) {
        Product product = resolveProduct(productIdentifier);

        boolean launcher = "__launcher__".equals(product.getCode());

        List<Object[]> rawViewers = launcher
                ? launcherLiveSessions.findLiveViewers(liveSince())
                : liveSessions.findLiveViewersByProduct(
                product.getId(),
                liveSince()
        );

        return rawViewers.stream()
                .filter(row -> {
                    if (version == null || version.isBlank()) {
                        return true;
                    }

                    String rowVersion = row[0] == null
                            ? "unknown"
                            : String.valueOf(row[0]);

                    return version.trim().equalsIgnoreCase(rowVersion);
                })
                .map(this::liveViewerMap)
                .toList();
    }


    private Map<String,Object> liveViewerMap(Object[] row) {
        Map<String,Object> item = new LinkedHashMap<>();
        item.put("version", row[0] == null ? "unknown" : String.valueOf(row[0]));
        item.put("user_id", row[1]); item.put("username", row[2]); item.put("display_name", row[3]);
        item.put("email", row[4]); item.put("avatar_url", row[5]); item.put("last_seen_at", row[6] == null ? null : row[6].toString());
        return item;
    }

    private Map<String, Long> launcherReleaseUsage() {
        Map<String, Long> usage = new LinkedHashMap<>();
        for (Object[] row : launcherLiveSessions.countLiveUsersByVersion(liveSince())) {
            if (row[0] != null) usage.put(String.valueOf(row[0]), row[1] == null ? 0L : ((Number) row[1]).longValue());
        }
        return usage;
    }

    private List<Map<String, Object>> launcherLiveVersionItems() {
        return launcherLiveSessions.countLiveUsersByVersion(liveSince()).stream().map(row -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("version", row[0] == null ? "unknown" : String.valueOf(row[0]));
            item.put("online_users", row[1] == null ? 0L : ((Number) row[1]).longValue());
            item.put("viewers", List.of());
            return item;
        }).toList();
    }

    /** Dashboard summary. Product list values are current product-process sessions, not license seats. */
    public Map<String, Object> adminLiveSummary() {
        // Ensure the internal launcher product is visible in the dashboard even
        // before an administrator has opened the launcher release-management page.
        if (products.findByCode("__launcher__").isEmpty()) resolveProduct("__launcher__");
        Map<Long, Long> counts = currentLiveCounts();
        List<Map<String, Object>> items = products.findAll().stream()
                .filter(product -> !"deleted".equals(product.getStatus()) && !"purged".equals(product.getStatus()))
                .map(product -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("product_id", product.getCode());
                    item.put("display_name", product.getDisplayName());
                    boolean launcher = "__launcher__".equals(product.getCode());
                    item.put("online_users", launcher ? launcherLiveSessions.countLiveUsers(liveSince()) : counts.getOrDefault(product.getId(), 0L));
                    item.put("versions", launcher ? launcherLiveVersionItems() : liveVersionItems(product.getId()));
                    return item;
                }).toList();
        long activeProductCount = items.stream()
                .filter(item -> ((Number) item.get("online_users")).longValue() > 0)
                .count();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("active_products", activeProductCount);
        result.put("window_seconds", 45);
        result.put("items", items);
        return result;
    }

    private List<Map<String, Object>> liveVersionItems(Long productId) {
        return liveSessions.countLiveUsersByProductAndVersion(productId, liveSince()).stream()
                .map(row -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("version", row[0] == null ? "unknown" : String.valueOf(row[0]));
                    item.put("online_users", row[1] == null ? 0L : ((Number) row[1]).longValue());
                    return item;
                }).toList();
    }

    private Map<Long, Long> currentLiveCounts() {
        Map<Long, Long> result = new LinkedHashMap<>();
        for (Object[] row : liveSessions.countLiveUsersByAllProducts(liveSince())) {
            if (row[0] != null) {
                result.put(((Number) row[0]).longValue(), row[1] == null ? 0L : ((Number) row[1]).longValue());
            }
        }
        return result;
    }

    private static Instant liveSince() {
        return Instant.now().minusSeconds(45);
    }

    /** Deletes a release permanently (admin action); the package file is removed as well. */
    @Transactional
    public Map<String, Object> adminDeleteRelease(String productIdentifier, String version, java.util.function.Consumer<String> packageFileRemover) {
        Product product = resolveProduct(productIdentifier);
        if ("purged".equalsIgnoreCase(product.getStatus())) throw new ConflictException("purged_product_history_is_read_only");
        ProductRelease release = releases.findByProductIdAndReleaseVersion(product.getId(), version)
                .orElseThrow(() -> new NotFoundException("release_not_found"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("product_id", product.getCode());
        result.put("version", version);
        releases.delete(release);
        if (packageFileRemover != null && release.getPackagePath() != null) {
            packageFileRemover.accept(release.getPackagePath());
        }
        // the optional Windows setup installer is referenced from the manifest
        if (packageFileRemover != null && release.getManifestJson() != null && !release.getManifestJson().isBlank()) {
            try {
                Map<String, Object> manifest = new tools.jackson.databind.json.JsonMapper().readValue(
                        release.getManifestJson(), new tools.jackson.core.type.TypeReference<Map<String, Object>>() { });
                for (String artifactKey : List.of("setup_path", "setup_msi_path")) {
                    Object artifactPath = manifest.get(artifactKey);
                    if (artifactPath != null && !String.valueOf(artifactPath).isBlank()) {
                        packageFileRemover.accept(String.valueOf(artifactPath));
                    }
                }
            } catch (Exception ignored) { }
        }
        result.put("deleted", true);
        return result;
    }

    private Map<String, Object> releaseMap(ProductRelease r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getExternalId()); m.put("database_id", r.getId()); m.put("version", r.getReleaseVersion()); m.put("channel", r.getChannel());
        m.put("status", r.getStatus()); m.put("platform", "windows"); m.put("architecture", "x64");
        m.put("size_bytes", r.getPackageSize()); m.put("sha256", r.getPackageSha256());
        m.put("min_launcher_version", r.getMinLauncherVersion());
        Map<String, Object> artifactManifest = parseReleaseManifest(r.getManifestJson());
        m.put("driver_required", Boolean.TRUE.equals(artifactManifest.get("driver_required")));
        m.put("has_setup", isExistingFile(artifactManifest.get("setup_path")));
        m.put("has_msi", isExistingFile(artifactManifest.get("setup_msi_path")));
        m.put("setup_size", artifactManifest.get("setup_size"));
        m.put("setup_msi_size", artifactManifest.get("setup_msi_size"));
        m.put("published_at", r.getPublishedAt() == null ? null : r.getPublishedAt().toString());
        m.put("created_at", r.getCreatedAt() == null ? null : r.getCreatedAt().toString());
        return m;
    }

    private Map<String, Object> parseReleaseManifest(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return new tools.jackson.databind.json.JsonMapper().readValue(raw,
                    new tools.jackson.core.type.TypeReference<Map<String, Object>>() { });
        } catch (Exception ignored) { return Map.of(); }
    }

    private boolean isExistingFile(Object rawPath) {
        if (rawPath == null || String.valueOf(rawPath).isBlank()) return false;
        try { return java.nio.file.Files.isRegularFile(java.nio.file.Path.of(String.valueOf(rawPath)).toAbsolutePath().normalize()); }
        catch (Exception ignored) { return false; }
    }

    private boolean notExpired(License l) { return l.getExpiresAt() == null || !l.getExpiresAt().isBefore(Instant.now()); }
    private static boolean contains(Map<String,Object> m, String... keys) { for (String k:keys) if (m.containsKey(k)) return true; return false; }
    private static String firstString(Map<String,Object> m, String... keys) { for (String k:keys) if(m.get(k)!=null) return String.valueOf(m.get(k)); return null; }
    private static String stringOrDefault(Map<String,Object> m,String d,String... keys){String v=firstString(m,keys);return v==null?d:v;}
    private static Long longValue(Map<String,Object> m,String... keys){String v=firstString(m,keys);return v==null?null:Long.valueOf(v);}
    private static long longOrDefault(Map<String,Object> m,long d,String... keys){Long v=longValue(m,keys);return v==null?d:v;}
    private static int intValue(Map<String,Object> m,int d,String... keys){Long v=longValue(m,keys);return v==null?d:Math.toIntExact(v);}
    private static boolean boolValue(Map<String,Object> m,boolean d,String... keys){String v=firstString(m,keys);return v==null?d:Boolean.parseBoolean(v);}
    private static String featuresJson(Object value) {
        if (value == null) return "[]";
        if (value instanceof String s) {
            if (s.trim().startsWith("[")) return s;
            return "[\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"]";
        }
        if (value instanceof List<?> list) {
            return list.stream()
                    .map(v -> "\"" + String.valueOf(v).replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
                    .collect(java.util.stream.Collectors.joining(",", "[", "]"));
        }
        return "[]";
    }

    private Plan resolvePlan(String identifier) {
        if (identifier == null || identifier.isBlank()) throw new NotFoundException("plan_not_found");
        try {
            Plan byDatabaseId = plans.findById(Long.valueOf(identifier)).orElse(null);
            if (byDatabaseId != null) return byDatabaseId;
        } catch (NumberFormatException ignored) { }
        return plans.findByExternalId(identifier).orElseThrow(() -> new NotFoundException("plan_not_found"));
    }

    private Map<String,Object> planMapSnake(Plan p) {
        Map<String,Object> m = planMap(p);
        m.put("product_id", products.findById(p.getProductId()).map(Product::getCode).orElse(String.valueOf(p.getProductId())));
        m.put("plan_id", p.getExternalId()); m.put("database_id", p.getId()); m.put("plan_key", p.getPlanKey()); m.put("display_name", p.getDisplayName());
        m.put("display_name_fa", p.getDisplayNameFa()); m.put("display_name_en", p.getDisplayNameEn());
        m.put("duration_seconds", p.getDurationSeconds()); m.put("seat_quantity", p.getSeatQuantity());
        m.put("max_cart_quantity", p.getMaxCartQuantity());
        m.put("price_amount", p.getPriceAmount()); m.put("features", parseJsonList(p.getFeaturesJson()));
        m.put("is_public", p.isPublicPlan()); m.put("is_active", p.isActive()); m.put("sort_order", p.getSortOrder());
        return m;
    }

    private static Object parseJsonList(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try { return new tools.jackson.databind.json.JsonMapper().readValue(raw, new tools.jackson.core.type.TypeReference<List<String>>() {}); }
        catch (Exception ignored) { return List.of(raw); }
    }

    private Map<String,Object> categorySummary(GameCategory c) {
        Map<String,Object> m = new LinkedHashMap<>();
        m.put("id", c.getId()); m.put("slug", c.getSlug()); m.put("name_fa", c.getNameFa());
        m.put("name_en", c.getNameEn()); m.put("icon_url", c.getIconUrl()); m.put("accent_color", c.getAccentColor());
        return m;
    }

    private Map<String, Object> productSummary(Product p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getCode()); m.put("database_id", p.getId()); m.put("code", p.getCode()); m.put("product_id", p.getCode());
        m.put("displayName", p.getDisplayName()); m.put("display_name", p.getDisplayName());
        m.put("description", p.getDescription()); m.put("status", p.getStatus());
        m.put("icon_url", p.getIconUrl());
        m.put("banner_url", p.getBannerUrl());
        m.put("category_id", p.getCategoryId());
        m.put("category", p.getCategoryId() == null ? null : categories.findById(p.getCategoryId()).map(this::categorySummary).orElse(null));
        m.put("trial_features", parseJsonList(p.getTrialFeaturesJson()));
        m.put("trial_features_json", p.getTrialFeaturesJson());
        m.put("created_at", p.getCreatedAt() == null ? null : p.getCreatedAt().toString());
        return m;
    }

    private Map<String, Object> productDetail(Product p) {
        return productSummary(p);
    }

    private Map<String, Object> planMap(Plan plan) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", plan.getExternalId());
        m.put("database_id", plan.getId());
        m.put("productId", products.findById(plan.getProductId()).map(Product::getCode).orElse(String.valueOf(plan.getProductId())));
        m.put("planKey", plan.getPlanKey());
        m.put("displayName", plan.getDisplayName());
        m.put("displayNameFa", plan.getDisplayNameFa());
        m.put("displayNameEn", plan.getDisplayNameEn());
        m.put("durationSeconds", plan.getDurationSeconds());
        m.put("seatQuantity", plan.getSeatQuantity());
        m.put("maxHwid", plan.getMaxHwid());
        m.put("maxCartQuantity", plan.getMaxCartQuantity());
        m.put("priceAmount", plan.getPriceAmount());
        m.put("currency", "IRR");
        m.put("featuresJson", plan.getFeaturesJson());
        m.put("publicPlan", plan.isPublicPlan());
        m.put("active", plan.isActive());
        m.put("sortOrder", plan.getSortOrder());
        return m;
    }
}