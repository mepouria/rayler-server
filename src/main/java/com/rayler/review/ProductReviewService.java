package com.rayler.review;

import com.rayler.domain.review.ProductReview;
import com.rayler.domain.review.ProductReviewRepository;
import com.rayler.domain.product.Product;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.ConflictException;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.NotFoundException;
import com.rayler.product.ProductService;
import com.rayler.settings.SettingsService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class ProductReviewService {
    private final ProductReviewRepository reviews;
    private final ProductService products;
    private final UserRepository users;
    private final SettingsService settings;
    private final com.rayler.gamification.ArenaService gamification;
    private final com.rayler.gamification.ProfanityGuard profanity;
    @PersistenceContext
    private EntityManager em;

    public ProductReviewService(ProductReviewRepository reviews, ProductService products, UserRepository users, SettingsService settings, com.rayler.gamification.ArenaService gamification, com.rayler.gamification.ProfanityGuard profanity) {
        this.reviews = reviews;
        this.products = products;
        this.users = users;
        this.settings = settings;
        this.gamification = gamification;
        this.profanity = profanity;
    }


    /** Buyer = at least one paid order containing this product, or one non-trial license for it. */
    private boolean hasPurchased(Long productId, Long userId) {
        Long orders = em.createQuery(
                        "select count(oi.id) from com.rayler.domain.payment.OrderItem oi " +
                                "where oi.productId=:pid and exists (select o.id from com.rayler.domain.payment.Order o " +
                                "where o.id=oi.orderId and o.accountId=:uid and o.status='paid')", Long.class)
                .setParameter("pid", productId).setParameter("uid", userId).getSingleResult();
        if (orders != null && orders > 0) return true;
        Long licenses = em.createQuery(
                        "select count(l.id) from com.rayler.domain.license.License l " +
                                "where l.productId=:pid and l.ownerUserId=:uid and l.source<>'trial'", Long.class)
                .setParameter("pid", productId).setParameter("uid", userId).getSingleResult();
        return licenses != null && licenses > 0;
    }

    public Map<String, Object> list(String productCode, int page, int size) {
        Product p = products.resolveProduct(productCode);
        Page<ProductReview> data = reviews.findByProductIdAndStatus(p.getId(), "published", PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)), Sort.by(Sort.Direction.DESC, "createdAt")));
        Map<String, Object> result = pageMap(data);
        result.put("requireApproval", settings.isOn(SettingsService.REVIEWS_REQUIRE_APPROVAL));
        return result;
    }
    /** Admin review queue with product filter and free-text search (user, product, review text). */
    public Map<String,Object> adminList(String status, String product, String q, int page, int size) {
        Long productId = null;
        if (product != null && !product.isBlank()) {
            try { productId = products.resolveProduct(product.trim()).getId(); }
            catch (Exception e) { productId = -1L; }
        }
        String term = (q == null || q.isBlank()) ? null : q.trim().toLowerCase();

        StringBuilder where = new StringBuilder();
        where.append(" where 1=1");
        if (status != null && !status.isBlank()) where.append(" and r.status = :status");
        if (productId != null) where.append(" and r.productId = :productId");
        if (term != null) {
            where.append("""
             and (lower(coalesce(r.title,'')) like :term
              or lower(r.body) like :term
              or exists (select u2.userId from com.rayler.domain.user.User u2
                         where u2.userId = r.userId
                           and (lower(coalesce(u2.username,'')) like :term
                             or lower(coalesce(u2.displayName,'')) like :term
                             or lower(coalesce(u2.email,'')) like :term
                             or lower(coalesce(u2.phone,'')) like :term))
              or exists (select p2.id from com.rayler.domain.product.Product p2
                         where p2.id = r.productId
                           and (lower(coalesce(p2.code,'')) like :term
                             or lower(coalesce(p2.displayName,'')) like :term)))""");
        }

        var dataQuery = em.createQuery(
                "select r from com.rayler.domain.review.ProductReview r" + where + " order by r.createdAt desc",
                ProductReview.class);
        var countQuery = em.createQuery(
                "select count(r.id) from com.rayler.domain.review.ProductReview r" + where, Long.class);

        if (status != null && !status.isBlank()) {
            dataQuery.setParameter("status", status);
            countQuery.setParameter("status", status);
        }
        if (productId != null) {
            dataQuery.setParameter("productId", productId);
            countQuery.setParameter("productId", productId);
        }
        if (term != null) {
            dataQuery.setParameter("term", "%" + term + "%");
            countQuery.setParameter("term", "%" + term + "%");
        }

        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        List<ProductReview> items = dataQuery
                .setFirstResult(safePage * safeSize)
                .setMaxResults(safeSize)
                .getResultList();
        long total = ((Number) countQuery.getSingleResult()).longValue();

        Map<String,Object> out = new LinkedHashMap<>();
        out.put("items", items.stream().map(this::map).toList());
        out.put("total", total);
        out.put("page", safePage);
        out.put("size", safeSize);
        return out;
    }

    /**
     * Ratings are gone: reviews are text only. When the admin enabled moderation
     * the review starts as "pending" and only appears after admin approval;
     * otherwise it is published immediately.
     */
    @Transactional
    public Map<String, Object> create(String productCode, Long userId, Map<String, Object> b, boolean admin) {
        User author = users.findById(userId).orElseThrow(() -> new NotFoundException("user_not_found"));
        if (com.rayler.gamification.ArenaService.isBadSportActive(author)) throw new ForbiddenException("bad_sport_restricted");
        Product p = products.resolveProduct(productCode);
        if (!"active".equals(p.getStatus())) throw new NotFoundException("product_not_found");
        if((admin||hasPurchased(p.getId(),userId)) ? false : settings.isOn(SettingsService.REVIEWS_REQUIRE_PURCHASE))
            throw new ForbiddenException("review_purchase_required");
        if (reviews.findByProductIdAndUserId(p.getId(), userId).isPresent())
            throw new ConflictException("review_already_exists");
        String body = required(b, "body");
        if (body.length() < 10 || body.length() > 2000)
            throw new IllegalArgumentException("review_body_length_invalid");
        profanity.scan(userId, body, "نقد محصول");
        // Staff reviews are published immediately; member reviews still
        // follow the global moderation policy.
        boolean requireApproval = settings.isOn(SettingsService.REVIEWS_REQUIRE_APPROVAL) && !admin;
        ProductReview r = ProductReview.builder().productId(p.getId()).userId(userId).rating(null).title(trim(b.get("title"), 120)).body(body).status(requireApproval ? "pending" : "published").build();
        try {
            ProductReview saved = reviews.saveAndFlush(r);
            if (!requireApproval) gamification.onReviewApproved(userId, "review:" + saved.getId());
            return map(saved);
        } catch (DataIntegrityViolationException duplicate) {
            throw new ConflictException("review_already_exists");
        }
    }

    @Transactional
    public Map<String, Object> update(String reviewExternalId, Long userId, Map<String, Object> b, boolean admin) {
        ProductReview r = reviews.findById(resolveId(reviewExternalId)).orElseThrow(() -> new NotFoundException("review_not_found"));
        if (!admin && !r.getUserId().equals(userId)) throw new ForbiddenException("review_access_denied");
        if (b.containsKey("title")) r.setTitle(trim(b.get("title"), 120));
        if (b.containsKey("body")) {
            String body = required(b, "body");
            if (body.length() < 10 || body.length() > 2000)
                throw new IllegalArgumentException("review_body_length_invalid");
            r.setBody(body);
        }
        if (admin && b.containsKey("status")) {
            String status = String.valueOf(b.get("status"));
            if (!Set.of("published", "hidden", "pending").contains(status))
                throw new IllegalArgumentException("invalid_review_status");
            if ("published".equals(status) && !"published".equals(r.getStatus())) {
                gamification.onReviewApproved(r.getUserId(), "review:" + r.getId());
            }
            r.setStatus(status);
        }
        return map(reviews.save(r));
    }

    @Transactional
    public void delete(String ext, Long userId, boolean admin) {
        ProductReview r = reviews.findById(resolveId(ext)).orElseThrow(() -> new NotFoundException("review_not_found"));
        if (!admin && !r.getUserId().equals(userId)) throw new ForbiddenException("review_access_denied");
        reviews.delete(r);
    }

    public Map<String, Object> adminList(String status, int page, int size) {
        Page<ProductReview> data = status == null || status.isBlank() ? reviews.findAll(PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)), Sort.by(Sort.Direction.DESC, "createdAt"))) : reviews.findByStatus(status, PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)), Sort.by(Sort.Direction.DESC, "createdAt")));
        return pageMap(data);
    }

    private Map<String,Object> pageMap(Page<ProductReview> p){
        Map<Long, Map<String,Object>> gam = gamification.profiles(p.getContent().stream().map(ProductReview::getUserId).toList());
        Map<String,Object> m = new LinkedHashMap<>();
        m.put("items", p.getContent().stream().map(r -> map(r, gam)).toList());
        m.put("total", p.getTotalElements());
        m.put("page", p.getNumber());
        m.put("size", p.getSize());
        return m;
    }
    private Map<String, Object> map(ProductReview r) { return map(r, null); }

    private Map<String, Object> map(ProductReview r, Map<Long, Map<String,Object>> gam) {
        User u = users.findById(r.getUserId()).orElse(null);
        Product p = null;
        try {
            p = products.resolveProduct(String.valueOf(r.getProductId()));
        } catch (Exception ignored) {
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getExternalId());
        m.put("productId", p == null ? String.valueOf(r.getProductId()) : p.getCode());
        m.put("productName", p == null ? null : p.getDisplayName());
        m.put("rating", r.getRating());
        m.put("title", r.getTitle());
        m.put("body", r.getBody());
        m.put("status", r.getStatus());
        m.put("createdAt", r.getCreatedAt() == null ? null : r.getCreatedAt().toString());
        m.put("author", u == null ? "Rayler user" : (u.getDisplayName() != null ? u.getDisplayName() : u.getUsername()));
        m.put("username", u == null ? null : u.getUsername());
        m.put("avatarUrl", u == null ? null : u.getAvatarUrl());
        m.put("badSport", u != null && u.isBadSport());
        Map<String,Object> g = gam == null ? null : gam.get(r.getUserId());
        if (g != null && !g.containsKey("hidden")) {
            m.put("level", g.get("level"));
            m.put("rank", g.get("rank"));
        }
        return m;
    }

    private Long resolveId(String ext) {
        try {
            return Long.valueOf(ext);
        } catch (Exception ignored) {
            return reviews.findByExternalId(ext).map(ProductReview::getId).orElseThrow(() -> new NotFoundException("review_not_found"));
        }
    }

    private static String required(Map<String, Object> b, String k) {
        String s = trim(b.get(k), 2000);
        if (s == null) throw new IllegalArgumentException(k + "_required");
        return s;
    }

    private static String trim(Object v, int max) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        if (s.length() > max) throw new IllegalArgumentException("field_too_long");
        return s;
    }
}
