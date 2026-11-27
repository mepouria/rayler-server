package com.rayler.payment;

import com.rayler.domain.payment.ProductDiscount;
import com.rayler.domain.payment.ProductDiscountRepository;
import com.rayler.domain.product.ProductRepository;
import com.rayler.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class ProductDiscountService {
    private final ProductDiscountRepository discounts;
    private final ProductRepository products;

    public ProductDiscountService(ProductDiscountRepository discounts, ProductRepository products) {
        this.discounts = discounts;
        this.products = products;
    }

    @Transactional
    public Map<String,Object> adminCreate(Map<String,Object> body, Long adminId) {
        String name = text(body.get("name"));
        if (name.isBlank() || name.length() > 120) throw new IllegalArgumentException("invalid_product_discount_name");
        Integer percent = body.get("percent_off") == null ? null : integer(body.get("percent_off"));
        Long amount = body.get("amount_off") == null ? null : longValue(body.get("amount_off"));
        if ((percent == null) == (amount == null)) throw new IllegalArgumentException("choose_one_discount_type");
        if (percent != null && (percent < 1 || percent > 100)) throw new IllegalArgumentException("invalid_product_discount_percent");
        if (amount != null && amount < 1) throw new IllegalArgumentException("invalid_product_discount_amount");
        String scope = Objects.toString(body.getOrDefault("scope_type", "all"), "all").toLowerCase(Locale.ROOT);
        if (!Set.of("all", "selected").contains(scope)) throw new IllegalArgumentException("invalid_product_discount_scope");
        List<String> codes = parseCodes(body.get("product_codes"));
        if ("selected".equals(scope) && codes.isEmpty()) throw new IllegalArgumentException("product_discount_products_required");
        for (String code : codes) if (products.findByCode(code).isEmpty()) throw new IllegalArgumentException("product_discount_product_not_found");
        String note = text(body.get("badge_note"));
        if (note.length() > 12) throw new IllegalArgumentException("product_discount_badge_note_too_long");
        List<String> allowedUsers = parseUserIds(body.get("allowed_user_ids"));
        List<String> excludedUsers = parseUserIds(body.get("excluded_user_ids"));
        Set<String> overlap = new HashSet<>(allowedUsers);
        overlap.retainAll(excludedUsers);
        if (!overlap.isEmpty()) throw new IllegalArgumentException("product_discount_user_audience_conflict");
        Instant startsAt = instant(body.get("starts_at"));
        Instant endsAt = instant(body.get("ends_at"));
        if (startsAt != null && endsAt != null && !endsAt.isAfter(startsAt)) throw new IllegalArgumentException("invalid_product_discount_period");
        ProductDiscount saved = discounts.save(ProductDiscount.builder()
                .name(name).percentOff(percent).amountOff(amount).scopeType(scope)
                .productCodes(String.join("\n", codes))
                .allowedUserIds(String.join("\n", allowedUsers))
                .excludedUserIds(String.join("\n", excludedUsers))
                .badgeNote(note.isBlank() ? null : note)
                .startsAt(startsAt).endsAt(endsAt)
                .active(body.get("active") == null || Boolean.parseBoolean(String.valueOf(body.get("active"))))
                .createdByAdminId(adminId).build());
        return map(saved);
    }

    /** Full update of an existing campaign (the missing "edit" capability). */
    @Transactional
    public Map<String,Object> adminUpdate(Long id, Map<String,Object> body, Long adminId) {
        ProductDiscount discount = discounts.findById(id).orElseThrow(() -> new NotFoundException("product_discount_not_found"));
        if (body.containsKey("name")) {
            String name = text(body.get("name"));
            if (name.isBlank() || name.length() > 120) throw new IllegalArgumentException("invalid_product_discount_name");
            discount.setName(name);
        }
        if (body.containsKey("percent_off") || body.containsKey("amount_off")) {
            Integer percent = body.get("percent_off") == null ? null : integer(body.get("percent_off"));
            Long amount = body.get("amount_off") == null ? null : longValue(body.get("amount_off"));
            if ((percent == null) == (amount == null)) throw new IllegalArgumentException("choose_one_discount_type");
            if (percent != null && (percent < 1 || percent > 100)) throw new IllegalArgumentException("invalid_product_discount_percent");
            if (amount != null && amount < 1) throw new IllegalArgumentException("invalid_product_discount_amount");
            discount.setPercentOff(percent);
            discount.setAmountOff(amount);
        }
        if (body.containsKey("scope_type")) {
            String scope = Objects.toString(body.getOrDefault("scope_type", "all"), "all").toLowerCase(Locale.ROOT);
            if (!Set.of("all", "selected").contains(scope)) throw new IllegalArgumentException("invalid_product_discount_scope");
            discount.setScopeType(scope);
        }
        if (body.containsKey("product_codes")) {
            List<String> codes = parseCodes(body.get("product_codes"));
            if ("selected".equals(discount.getScopeType()) && codes.isEmpty()) throw new IllegalArgumentException("product_discount_products_required");
            for (String code : codes) if (products.findByCode(code).isEmpty()) throw new IllegalArgumentException("product_discount_product_not_found");
            discount.setProductCodes(String.join("\n", codes));
        }
        if (body.containsKey("badge_note")) {
            String note = text(body.get("badge_note"));
            if (note.length() > 12) throw new IllegalArgumentException("product_discount_badge_note_too_long");
            discount.setBadgeNote(note.isBlank() ? null : note);
        }
        if (body.containsKey("allowed_user_ids") || body.containsKey("excluded_user_ids")) {
            List<String> allowedUsers = parseUserIds(body.getOrDefault("allowed_user_ids", discount.getAllowedUserIds()));
            List<String> excludedUsers = parseUserIds(body.getOrDefault("excluded_user_ids", discount.getExcludedUserIds()));
            Set<String> overlap = new HashSet<>(allowedUsers);
            overlap.retainAll(excludedUsers);
            if (!overlap.isEmpty()) throw new IllegalArgumentException("product_discount_user_audience_conflict");
            discount.setAllowedUserIds(String.join("\n", allowedUsers));
            discount.setExcludedUserIds(String.join("\n", excludedUsers));
        }
        if (body.containsKey("starts_at") || body.containsKey("ends_at")) {
            Instant startsAt = body.containsKey("starts_at") ? instant(body.get("starts_at")) : discount.getStartsAt();
            Instant endsAt = body.containsKey("ends_at") ? instant(body.get("ends_at")) : discount.getEndsAt();
            if (startsAt != null && endsAt != null && !endsAt.isAfter(startsAt)) throw new IllegalArgumentException("invalid_product_discount_period");
            discount.setStartsAt(startsAt);
            discount.setEndsAt(endsAt);
        }
        if (body.containsKey("active")) {
            discount.setActive(Boolean.parseBoolean(String.valueOf(body.get("active"))));
        }
        return map(discounts.save(discount));
    }

    @Transactional(readOnly = true)
    public boolean hasActiveCampaignFor(String productCode) {
        String normalized = Objects.toString(productCode, "").trim().toLowerCase(Locale.ROOT);
        if (normalized.isBlank()) return false;
        return discounts.findAllByActiveTrueOrderByCreatedAtDesc().stream()
                .anyMatch(d -> "all".equals(d.getScopeType()) || split(d.getProductCodes()).contains(normalized));
    }

    @Transactional(readOnly = true)
    public Map<String,Object> adminList() {
        List<Map<String,Object>> rows = discounts.findAllByOrderByCreatedAtDesc().stream().map(this::map).toList();
        return Map.of("items", rows, "total", rows.size());
    }

    @Transactional
    public Map<String,Object> toggle(Long id, boolean active) {
        ProductDiscount discount = discounts.findById(id).orElseThrow(() -> new NotFoundException("product_discount_not_found"));
        discount.setActive(active);
        return map(discounts.save(discount));
    }

    @Transactional
    public void delete(Long id) {
        ProductDiscount discount = discounts.findById(id).orElseThrow(() -> new NotFoundException("product_discount_not_found"));
        discounts.delete(discount);
    }

    @Transactional(readOnly = true)
    public Map<String,Object> publicSummary(String productCode, long basePrice, Long userId) {
        ProductDiscount selected = select(productCode, basePrice, userId);
        if (selected == null || basePrice <= 0) return Map.of("on_sale", false, "original_price", basePrice, "sale_price", basePrice, "discount_amount", 0L, "discount_percent", 0);
        long amount = compute(selected, basePrice);
        int percent = (int)Math.min(100, Math.round(amount * 100.0 / basePrice));
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("on_sale", amount > 0); result.put("original_price", basePrice);
        result.put("sale_price", basePrice - amount); result.put("discount_amount", amount);
        result.put("discount_percent", percent); result.put("discount_note", selected.getBadgeNote());
        result.put("discount_name", selected.getName()); result.put("discount_id", selected.getId());
        return result;
    }

    @Transactional(readOnly = true)
    public long discountFor(String productCode, long basePrice, Long userId) {
        ProductDiscount selected = select(productCode, basePrice, userId);
        return selected == null || basePrice <= 0 ? 0 : compute(selected, basePrice);
    }

    private ProductDiscount select(String productCode, long basePrice, Long userId) {
        Instant now = Instant.now();
        String normalized = Objects.toString(productCode, "").trim().toLowerCase(Locale.ROOT);
        return discounts.findAllByActiveTrueOrderByCreatedAtDesc().stream()
                .filter(d -> (d.getStartsAt() == null || !d.getStartsAt().isAfter(now)))
                .filter(d -> (d.getEndsAt() == null || d.getEndsAt().isAfter(now)))
                .filter(d -> "all".equals(d.getScopeType()) || split(d.getProductCodes()).contains(normalized))
                .filter(d -> split(d.getAllowedUserIds()).isEmpty() || (userId != null && split(d.getAllowedUserIds()).contains(String.valueOf(userId))))
                .filter(d -> userId == null || !split(d.getExcludedUserIds()).contains(String.valueOf(userId)))
                // When campaigns overlap, apply the strongest eligible campaign; ties
                // retain the newest campaign because the repository is newest-first.
                .max(Comparator.comparingLong(d -> compute(d, basePrice)))
                .orElse(null);
    }

    private static long compute(ProductDiscount d, long base) {
        long amount = d.getAmountOff() != null ? d.getAmountOff()
                : Math.round(base * (d.getPercentOff() == null ? 0 : d.getPercentOff()) / 100.0);
        return Math.max(0, Math.min(base, amount));
    }

    private Map<String,Object> map(ProductDiscount d) {
        Map<String,Object> row = new LinkedHashMap<>();
        row.put("id", d.getId()); row.put("name", d.getName()); row.put("percent_off", d.getPercentOff());
        row.put("amount_off", d.getAmountOff()); row.put("scope_type", d.getScopeType());
        row.put("product_codes", split(d.getProductCodes()));
        row.put("allowed_user_ids", split(d.getAllowedUserIds()));
        row.put("excluded_user_ids", split(d.getExcludedUserIds()));
        row.put("badge_note", d.getBadgeNote());
        row.put("starts_at", d.getStartsAt() == null ? null : d.getStartsAt().toString());
        row.put("ends_at", d.getEndsAt() == null ? null : d.getEndsAt().toString());
        row.put("active", d.isActive()); row.put("created_at", d.getCreatedAt() == null ? null : d.getCreatedAt().toString());
        return row;
    }

    private static List<String> parseCodes(Object raw) {
        if (raw == null) return List.of();
        Collection<?> values = raw instanceof Collection<?> c ? c : List.of(String.valueOf(raw).split("[,;\\n]+"));
        return values.stream().map(v -> Objects.toString(v, "").trim().toLowerCase(Locale.ROOT))
                .filter(v -> !v.isBlank()).distinct().peek(v -> { if (!v.matches("[a-z0-9_-]{1,64}")) throw new IllegalArgumentException("invalid_product_code"); }).toList();
    }
    private static List<String> parseUserIds(Object raw) {
        if (raw == null) return List.of();
        Collection<?> values = raw instanceof Collection<?> c ? c : List.of(String.valueOf(raw).split("[,;\\n]+"));
        return values.stream().map(v -> Objects.toString(v, "").trim())
                .filter(v -> !v.isBlank()).distinct()
                .peek(v -> { try { long id = Long.parseLong(v); if (id < 1) throw new NumberFormatException(); } catch (NumberFormatException ex) { throw new IllegalArgumentException("invalid_product_discount_user_id"); } })
                .toList();
    }
    private static List<String> split(String raw) { return raw == null || raw.isBlank() ? List.of() : Arrays.stream(raw.split("\\R")).map(String::trim).filter(v -> !v.isBlank()).toList(); }
    private static Instant instant(Object raw) { return raw == null || String.valueOf(raw).isBlank() ? null : Instant.parse(String.valueOf(raw)); }
    private static String text(Object raw) { return raw == null ? "" : String.valueOf(raw).trim(); }
    private static int integer(Object raw) { return Integer.parseInt(String.valueOf(raw)); }
    private static long longValue(Object raw) { return Long.parseLong(String.valueOf(raw)); }
}
