package com.rayler.tutorial;

import com.rayler.domain.license.License;
import com.rayler.domain.license.LicenseMemberRepository;
import com.rayler.domain.license.LicenseRepository;
import com.rayler.domain.payment.Order;
import com.rayler.domain.payment.OrderItem;
import com.rayler.domain.payment.OrderRepository;
import com.rayler.domain.payment.OrderItemRepository;
import com.rayler.domain.payment.PaymentRepository;
import com.rayler.domain.product.Product;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.tutorial.ProductTutorialVideo;
import com.rayler.domain.tutorial.ProductTutorialVideoRepository;
import com.rayler.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

@Service
public class TutorialVideoService {
    private static final Pattern SAFE_URL = Pattern.compile("^(https://[^\\s<>\\\"']+|/media/[A-Za-z0-9_./%-]+)$", Pattern.CASE_INSENSITIVE);
    private final ProductTutorialVideoRepository videos;
    private final ProductRepository products;
    private final LicenseRepository licenses;
    private final LicenseMemberRepository members;
    private final OrderRepository orders;
    private final OrderItemRepository orderItems;
    private final PaymentRepository payments;

    public TutorialVideoService(ProductTutorialVideoRepository videos, ProductRepository products,
                                LicenseRepository licenses, LicenseMemberRepository members,
                                OrderRepository orders, OrderItemRepository orderItems, PaymentRepository payments) {
        this.videos = videos;
        this.products = products;
        this.licenses = licenses;
        this.members = members;
        this.orders = orders;
        this.orderItems = orderItems;
        this.payments = payments;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> mine(Long userId) {
        Set<Long> entitledProductIds = new LinkedHashSet<>();

        // هر لایسنس معتبر متعلق به کاربر، دسترسی آموزشی محصول را فراهم می‌کند.
        for (License license : licenses.findByOwnerUserIdOrderByCreatedAtDesc(userId)) {
            if (!isValidLearningLicense(license)) continue;

            entitledProductIds.add(license.getProductId());
        }

        // هر عضویت فعال در یک لایسنس معتبر نیز دسترسی آموزشی ایجاد می‌کند.
        for (var member : members.findByUserId(userId)) {
            if (!isActive(member.getStatus())) continue;

            licenses.findById(member.getLicenseId())
                    .filter(this::isValidLearningLicense)
                    .ifPresent(license ->
                            entitledProductIds.add(license.getProductId()));
        }

        return entitledProductIds.stream()
                .map(products::findById)
                .flatMap(Optional::stream)
                .sorted(Comparator.comparing(
                        Product::getDisplayName,
                        String.CASE_INSENSITIVE_ORDER))
                .map(product -> {
                    Map<String, Object> group = new LinkedHashMap<>();
                    group.put("product_id", product.getCode());
                    group.put("product_name", product.getDisplayName());
                    group.put("icon_url", product.getIconUrl());
                    group.put("videos",
                            videos.findByProductIdOrderBySortOrderAscCreatedAtAsc(product.getId())
                                    .stream()
                                    .filter(video -> isPublished(video.getStatus()))
                                    .map(this::map)
                                    .toList());
                    return group;
                })
                .filter(group -> !((List<?>) group.get("videos")).isEmpty())
                .toList();
    }

    private boolean isValidLearningLicense(License license) {
        String status = license.getStatus() == null
                ? ""
                : license.getStatus().trim().toLowerCase(Locale.ROOT);

        return !Set.of(
                "revoked",
                "deleted",
                "cancelled",
                "canceled",
                "fraud"
        ).contains(status);
    }
    @Transactional(readOnly = true)
    public List<Map<String,Object>> adminList(String productCode) {
        Product product = product(productCode);
        return videos.findByProductIdOrderBySortOrderAscCreatedAtAsc(product.getId()).stream().map(this::map).toList();
    }

    /**
     * Backward-compatible name used by admin tutorial controllers.
     * Returns every tutorial for the selected product, regardless of status.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> adminListAll(String productCode) {
        if (productCode == null || productCode.isBlank()) {
            throw new IllegalArgumentException(
                    "product_code_required_for_admin_tutorial_list"
            );
        }

        return adminList(productCode.trim());
    }

    @Transactional
    public Map<String,Object> create(String productCode, Map<String,Object> body, String actorId) {
        Product product = product(productCode);
        ProductTutorialVideo video = ProductTutorialVideo.builder()
                .productId(product.getId())
                .titleFa(required(body, "title_fa", 180))
                .titleEn(required(body, "title_en", 180))
                .captionFa(optional(body, "caption_fa", 8000))
                .captionEn(optional(body, "caption_en", 8000))
                .videoUrl(url(required(body, "video_url", 1024)))
                .thumbnailUrl(optionalUrl(body.get("thumbnail_url")))
                .durationLabel(optional(body, "duration_label", 32))
                .sortOrder(integer(body.get("sort_order"), 0))
                .status(status(body.get("status")))
                .createdBy(actorId)
                .build();
        return map(videos.save(video));
    }

    @Transactional
    public Map<String,Object> update(String productCode, String videoId, Map<String,Object> body) {
        Product product = product(productCode);
        ProductTutorialVideo video = videos.findByExternalIdAndProductId(videoId, product.getId())
                .orElseThrow(() -> new NotFoundException("tutorial_video_not_found"));
        if (body.containsKey("title_fa")) video.setTitleFa(required(body, "title_fa", 180));
        if (body.containsKey("title_en")) video.setTitleEn(required(body, "title_en", 180));
        if (body.containsKey("caption_fa")) video.setCaptionFa(optional(body, "caption_fa", 8000));
        if (body.containsKey("caption_en")) video.setCaptionEn(optional(body, "caption_en", 8000));
        if (body.containsKey("video_url")) video.setVideoUrl(url(required(body, "video_url", 1024)));
        if (body.containsKey("thumbnail_url")) video.setThumbnailUrl(optionalUrl(body.get("thumbnail_url")));
        if (body.containsKey("duration_label")) video.setDurationLabel(optional(body, "duration_label", 32));
        if (body.containsKey("sort_order")) video.setSortOrder(integer(body.get("sort_order"), 0));
        if (body.containsKey("status")) video.setStatus(status(body.get("status")));
        return map(videos.save(video));
    }

    @Transactional
    public void delete(String productCode, String videoId) {
        Product product = product(productCode);
        ProductTutorialVideo video = videos.findByExternalIdAndProductId(videoId, product.getId())
                .orElseThrow(() -> new NotFoundException("tutorial_video_not_found"));
        videos.delete(video);
    }

    private static boolean isSuccessfulOrder(String status) {
        if (status == null) return false;
        return Set.of("paid", "completed", "complete", "success", "succeeded", "settled", "verified", "fulfilled")
                .contains(status.trim().toLowerCase(Locale.ROOT));
    }
    private static boolean isActive(String status) {
        if (status == null) return false;
        return Set.of("active", "enabled", "valid").contains(status.trim().toLowerCase(Locale.ROOT));
    }
    private static boolean isSuccessfulPayment(String status) {
        if (status == null) return false;
        return Set.of("paid", "verified", "success", "succeeded", "settled", "completed")
                .contains(status.trim().toLowerCase(Locale.ROOT));
    }
    private static boolean isPurchaseSource(String source) {
        if (source == null) return false;
        return Set.of("purchase", "purchased", "checkout", "order", "payment", "store", "store_purchase", "paid_order").contains(source.trim().toLowerCase(Locale.ROOT));
    }
    private static boolean isPublished(String status) {
        // Old rows created before the status field was normalized may contain a
        // blank or legacy value. Only explicit non-public states should hide an
        // otherwise valid tutorial; this avoids silently dropping paid content.
        if (status == null || status.isBlank()) return true;
        return !Set.of("draft", "archived", "hidden", "disabled", "deleted", "private")
                .contains(status.trim().toLowerCase(Locale.ROOT));
    }

    private Product product(String code) { return products.findByCode(code).orElseThrow(() -> new NotFoundException("product_not_found")); }
    private static String required(Map<String,Object> b,String key,int max) { Object v=b.get(key);String s=v==null?"":String.valueOf(v).trim();if(s.isBlank()||s.length()>max)throw new IllegalArgumentException("tutorial_"+key+"_invalid");return s; }
    private static String optional(Map<String,Object> b,String key,int max) { Object v=b.get(key);if(v==null)return null;String s=String.valueOf(v).trim();if(s.length()>max)throw new IllegalArgumentException("tutorial_"+key+"_too_long");return s.isBlank()?null:s; }
    private static String url(String s) { if(!SAFE_URL.matcher(s).matches())throw new IllegalArgumentException("tutorial_video_url_must_be_https_or_media_path");return s; }
    private static String optionalUrl(Object raw) { if(raw==null||String.valueOf(raw).isBlank())return null;return url(String.valueOf(raw).trim()); }
    private static int integer(Object raw,int fallback) { if(raw==null)return fallback;try{return Math.max(0,Math.min(100000,Integer.parseInt(String.valueOf(raw))));}catch(NumberFormatException ex){return fallback;} }
    private static String status(Object raw) { String s=raw==null?"published":String.valueOf(raw).trim().toLowerCase(Locale.ROOT);if(!List.of("draft","published","archived").contains(s))throw new IllegalArgumentException("tutorial_status_invalid");return s; }
    private Map<String,Object> map(ProductTutorialVideo v) {
        Map<String,Object> m=new LinkedHashMap<>();m.put("id",v.getExternalId());m.put("title_fa",v.getTitleFa());m.put("title_en",v.getTitleEn());m.put("caption_fa",v.getCaptionFa());m.put("caption_en",v.getCaptionEn());m.put("video_url",v.getVideoUrl());m.put("thumbnail_url",v.getThumbnailUrl());m.put("duration_label",v.getDurationLabel());m.put("sort_order",v.getSortOrder());m.put("status",v.getStatus());m.put("created_at",v.getCreatedAt()==null?null:v.getCreatedAt().toString());return m;
    }
}
