package com.rayler.payment;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.rayler.domain.payment.*;
import com.rayler.domain.cart.CartItemRepository;
import com.rayler.domain.cart.ShoppingCartRepository;
import com.rayler.domain.product.Plan;
import com.rayler.domain.product.PlanRepository;
import com.rayler.domain.product.Product;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.LicenseException;
import com.rayler.exception.NotFoundException;
import com.rayler.license.LicenseService;
import com.rayler.notification.NotificationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@Service
public class PaymentService {
    private static final Set<Integer> ZARINPAL_OK_CODES = Set.of(100, 101);
    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final PaymentRepository payments;
    private final LicenseKeyDeliveryRepository deliveries;
    private final PlanRepository plans;
    private final ProductRepository products;
    private final UserRepository users;
    private final LicenseService licenses;
    private final ShoppingCartRepository carts;
    private final CartItemRepository cartItems;
    private final com.rayler.payment.DiscountService discountService;
    private final ProductDiscountService productDiscountService;
    private final NotificationService notifications;
    private final ReferralService referrals;
    private final com.rayler.gamification.ArenaService arena;
    private final com.rayler.wallet.WalletService wallet;
    private final JsonMapper json;
    private final SecureRandom random = new SecureRandom();

    @Value("${rayler.payment.zarinpal-enabled:false}") private boolean zarinpalEnabled;
    @Value("${rayler.payment.zarinpal-sandbox:true}") private boolean zarinpalSandbox;
    @Value("${rayler.payment.zarinpal-merchant-id:}") private String merchantId;
    @Value("${rayler.payment.callback-url:http://localhost:8000/v1/payment/callback}") private String callbackUrl;
    @Value("${rayler.payment.mock-enabled:false}") private boolean mockEnabled;
    @Value("${rayler.payment.debug:false}") private boolean debug;
    @Value("${rayler.payment.pending-order-timeout-hours:24}") private long pendingOrderTimeoutHours;
    @Value("${rayler.payment.delivery-secret:}") private String deliverySecret;

    public PaymentService(OrderRepository orders, OrderItemRepository items,
                          PaymentRepository payments, LicenseKeyDeliveryRepository deliveries,
                          PlanRepository plans, ProductRepository products, UserRepository users,
                          LicenseService licenses, JsonMapper json,
                          ShoppingCartRepository carts, CartItemRepository cartItems,
                          com.rayler.payment.DiscountService discountService, ProductDiscountService productDiscountService, NotificationService notifications, ReferralService referrals, com.rayler.gamification.ArenaService arena, com.rayler.wallet.WalletService wallet) {
        this.orders = orders; this.items = items; this.payments = payments; this.deliveries = deliveries;
        this.plans = plans; this.products = products; this.users = users; this.licenses = licenses; this.json = json;
        this.carts = carts; this.cartItems = cartItems; this.discountService = discountService; this.productDiscountService = productDiscountService; this.notifications = notifications; this.referrals = referrals;
        this.arena = arena; this.wallet = wallet;
    }

    private record CheckoutLine(Plan plan, Product product, int quantity, Long cartItemId) {}

    @Transactional
    public Map<String,Object> checkout(Long accountId, Map<String,Object> body) {
        String idem = str(body.get("idempotency_key"), body.get("idempotencyKey"));
        if (idem != null) {
            if (idem.length() < 8 || idem.length() > 64) throw new IllegalArgumentException("invalid_idempotency_key");
            Optional<Order> existing = orders.findByIdempotencyKey(idem);
            if (existing.isPresent()) {
                Order o = existing.get();
                if (!o.getAccountId().equals(accountId)) throw new IllegalArgumentException("idempotency_key_already_used");
                // A terminal (failed) order must not poison the idempotency key
                // forever: retrying the same cart creates a fresh order instead
                // of returning a dead payment URL for the rest of time.
                if ("failed".equalsIgnoreCase(o.getStatus())) {
                    idem = idem + "-retry-" + java.util.UUID.randomUUID().toString().substring(0, 8);
                } else {
                    Payment p = payments.findFirstByOrderIdOrderByCreatedAtDesc(o.getId()).orElse(null);
                    return checkoutResult(o, p);
                }
            }
        }

        List<CheckoutLine> lines = new ArrayList<>();
        Object rawItems = body.get("items");
        if (rawItems instanceof List<?> requested && !requested.isEmpty()) {
            if (requested.size() > 20) throw new IllegalArgumentException("checkout_item_limit_exceeded");
            Set<Long> seen = new HashSet<>();
            for (Object value : requested) {
                if (!(value instanceof Map<?,?> row)) throw new IllegalArgumentException("invalid_checkout_item");
                Object planRaw = row.containsKey("plan_id") ? row.get("plan_id") : row.get("planId");
                Object qtyRaw = row.get("quantity");
                Plan plan = resolveCheckoutPlan(planRaw);
                if (!seen.add(plan.getId())) throw new IllegalArgumentException("duplicate_checkout_plan");
                int quantity = qtyRaw == null ? 1 : Integer.parseInt(String.valueOf(qtyRaw));
                if (quantity < 1 || quantity > 100) throw new IllegalArgumentException("checkout_quantity_out_of_range");
                Product product = validateCheckoutPlan(plan);
                Object cartItemRaw = row.get("cart_item_id");
                Long cartItemId = cartItemRaw == null ? null : Long.valueOf(String.valueOf(cartItemRaw));
                lines.add(new CheckoutLine(plan, product, quantity, cartItemId));
            }
        } else {
            Object planRaw = body.get("plan_id") == null ? body.get("planId") : body.get("plan_id");
            Plan plan = resolveCheckoutPlan(planRaw);
            Product product = validateCheckoutPlan(plan);
            lines.add(new CheckoutLine(plan, product, 1, null));
        }

        if (lines.isEmpty()) throw new IllegalArgumentException("cart_empty");

        // Enforce product-level cart caps here too, so direct checkout API calls
        // cannot bypass the same limit applied by the cart endpoints.
        Map<Long, Integer> quantitiesByProduct = new HashMap<>();
        Map<Long, Integer> limitsByProduct = new HashMap<>();
        for (CheckoutLine line : lines) {
            Long productId = line.product().getId();
            quantitiesByProduct.merge(productId, line.quantity(), Integer::sum);
            int cap = line.plan().getMaxCartQuantity();
            if (cap > 0) limitsByProduct.merge(productId, cap, Math::min);
        }
        for (Map.Entry<Long, Integer> entry : limitsByProduct.entrySet()) {
            if (quantitiesByProduct.getOrDefault(entry.getKey(), 0) > entry.getValue()) {
                throw new IllegalArgumentException("cart_product_quantity_limit_reached");
            }
        }

        String currency = lines.get(0).plan().getCurrency().toUpperCase(Locale.ROOT);
        long totalAmount = 0L;
        for (CheckoutLine line : lines) {
            if (!currency.equals(line.plan().getCurrency().toUpperCase(Locale.ROOT)))
                throw new IllegalArgumentException("mixed_currency_checkout_not_supported");
            totalAmount = Math.addExact(totalAmount, Math.multiplyExact(line.plan().getPriceAmount(), line.quantity()));
        }

        // Product discounts are resolved from active server-side campaigns. The browser
        // never submits a discounted price; every plan price and campaign is re-read here.
        long productDiscountAmount = 0L;
        for (CheckoutLine line : lines) {
            long perUnitDiscount = productDiscountService.discountFor(line.product().getCode(), line.plan().getPriceAmount(), accountId);
            productDiscountAmount = Math.addExact(productDiscountAmount, Math.multiplyExact(perUnitDiscount, line.quantity()));
        }
        long amountAfterProductDiscount = Math.max(0, totalAmount - productDiscountAmount);

        // Coupon codes stack on top of product campaigns, calculated from the sale subtotal.
        String discountCodeRaw = str(body.get("discount_code"), body.get("discountCode"));
        String appliedCode = null; long discountAmount = 0L;
        if (discountCodeRaw != null && !discountCodeRaw.isBlank()) {
            List<String> checkoutProductCodes = lines.stream().map(line -> line.product().getCode()).distinct().toList();
            Map<String, Object> preview = discountService.validate(discountCodeRaw, amountAfterProductDiscount, currency, accountId, checkoutProductCodes);
            appliedCode = String.valueOf(preview.get("code"));
            discountAmount = ((Number) preview.get("discount_amount")).longValue();
            // Atomic reservation is committed with the pending order, preventing concurrent
            // checkouts from overspending the final redemption.
            discountService.reserve(discountCodeRaw, amountAfterProductDiscount, currency, accountId, checkoutProductCodes);
        }
        long payableAmount = Math.max(0, Math.subtractExact(amountAfterProductDiscount, discountAmount));

        Order order = orders.save(Order.builder().accountId(accountId).status("pending")
                .currency(currency).totalAmount(payableAmount).idempotencyKey(idem)
                .discountCode(appliedCode).discountAmount(discountAmount)
                .productDiscountAmount(productDiscountAmount).originalAmount(totalAmount)
                .build());
        for (CheckoutLine line : lines) {
            Plan plan = line.plan(); Product product = line.product();
            items.save(OrderItem.builder().orderId(order.getId()).planId(plan.getId()).productId(product.getId())
                    .planKeySnapshot(plan.getPlanKey()).priceAmount(plan.getPriceAmount()).currency(currency)
                    .durationSeconds(plan.getDurationSeconds()).seatQuantity(plan.getSeatQuantity())
                    .quantity(line.quantity()).cartItemId(line.cartItemId())
                    .featuresJson(plan.getFeaturesJson()).build());
        }

        Payment payment; String paymentUrl;
        boolean useWallet = Boolean.parseBoolean(String.valueOf(body.getOrDefault("use_wallet", body.getOrDefault("useWallet", false))));
        if (payableAmount == 0L || (useWallet && wallet.tryDebit(accountId, payableAmount, "order:" + order.getExternalId(), order.getExternalId()))) {
            Instant paidAt = Instant.now();
            order.setStatus("paid"); order.setPaidAt(paidAt); orders.save(order);
            referrals.onPaidOrder(order);
            arena.onPaidOrder(accountId, payableAmount, order.getExternalId());
            payment = payments.save(Payment.builder().orderId(order.getId()).provider("free")
                    .providerAuthority("FREE-" + UUID.randomUUID().toString().replace("-", ""))
                    .amountMinor(0L).currency(currency).status("paid").verifiedAt(paidAt).paidAt(paidAt).build());
            fulfill(order);
            notifications.create(order.getAccountId(), "purchase", "خرید با موفقیت ثبت شد",
                    "سفارش " + order.getExternalId() + " با تخفیف کامل ثبت و دسترسی آن آماده شد.",
                    "/account/orders", "purchase-paid:" + order.getId());
            clearPurchasedCart(order);
            paymentUrl = "/purchase/success?order=" + order.getExternalId();
        } else if (mockEnabled && debug && !zarinpalEnabled) {
            String authority = "MOCK-" + UUID.randomUUID().toString().replace("-", "");
            payment = payments.save(Payment.builder().orderId(order.getId()).provider("mock")
                    .providerAuthority(authority).amountMinor(order.getTotalAmount()).currency(order.getCurrency())
                    .status("created").build());
            paymentUrl = callbackUrl.replace("/v1/payment/callback", "/v1/payment/mock-callback") + "?authority=" + authority;
        } else if (zarinpalEnabled) {
            ZarinpalRequest response = requestZarinpal(order, lines.get(0).product(), lines.get(0).plan());
            payment = payments.save(Payment.builder().orderId(order.getId()).provider("zarinpal")
                    .providerAuthority(response.authority()).amountMinor(zarinpalAmount(order)).currency("IRR")
                    .status("created").build());
            String start = zarinpalSandbox ? "https://sandbox.zarinpal.com/pg/StartPay/" : "https://www.zarinpal.com/pg/StartPay/";
            paymentUrl = start + response.authority();
        } else {
            throw new IllegalStateException("payment_provider_not_configured");
        }
        Map<String,Object> result = checkoutResult(order, payment, paymentUrl);
        result.put("item_count", lines.size());
        result.put("discount_code", appliedCode);
        result.put("discount_amount", discountAmount);
        result.put("product_discount_amount", productDiscountAmount);
        result.put("original_amount", totalAmount);
        result.put("free_order", payableAmount == 0L);
        return result;
    }

    private Plan resolveCheckoutPlan(Object raw) {
        if (raw == null) throw new IllegalArgumentException("plan_id_required");
        String value = String.valueOf(raw);
        try { return plans.findById(Long.valueOf(value)).orElseThrow(() -> new IllegalArgumentException("plan_not_found")); }
        catch (NumberFormatException ignored) { return plans.findByExternalId(value).orElseThrow(() -> new IllegalArgumentException("plan_not_found")); }
    }

    private Product validateCheckoutPlan(Plan plan) {
        if (!plan.isActive()) throw new IllegalArgumentException("plan_inactive");
        if (!plan.isPublicPlan()) throw new IllegalArgumentException("plan_not_available");
        Product product = products.findById(plan.getProductId()).orElseThrow(() -> new IllegalArgumentException("product_not_found"));
        if (!"active".equals(product.getStatus())) throw new IllegalArgumentException("product_not_active");
        if (plan.getPriceAmount() <= 0) throw new IllegalArgumentException("free_plan_cannot_use_paid_checkout");
        if (!"IRR".equalsIgnoreCase(plan.getCurrency())) throw new IllegalArgumentException("unsupported_currency");
        if (plan.getSeatQuantity() < 1 || plan.getSeatQuantity() > 10) throw new IllegalArgumentException("plan_exceeds_max_license_seats");
        return product;
    }

    private Map<String,Object> checkoutResult(Order order, Payment payment) {
        if (payment != null && "free".equals(payment.getProvider())) {
            return checkoutResult(order, payment, "/purchase/success?order=" + order.getExternalId());
        }
        return checkoutResult(order, payment, payment == null ? null : ("mock".equals(payment.getProvider())
                ? callbackUrl.replace("/v1/payment/callback", "/v1/payment/mock-callback") + "?authority=" + payment.getProviderAuthority()
                : (zarinpalSandbox ? "https://sandbox.zarinpal.com/pg/StartPay/" : "https://www.zarinpal.com/pg/StartPay/") + payment.getProviderAuthority()));
    }
    private Map<String,Object> checkoutResult(Order order, Payment payment, String url) {
        Map<String,Object> m = new LinkedHashMap<>(); m.put("order_id", order.getExternalId()); m.put("database_id", order.getId()); m.put("payment_url", url);
        m.put("amount", order.getTotalAmount()); m.put("currency", order.getCurrency());
        m.put("discount_code", order.getDiscountCode()); m.put("discount_amount", order.getDiscountAmount());
        m.put("product_discount_amount", order.getProductDiscountAmount());
        return m;
    }

    /** Zarinpal v4 verification and request amounts are kept in Rials. */
    private static long zarinpalAmount(Order order) {
        if ("IRT".equalsIgnoreCase(order.getCurrency())) {
            return Math.multiplyExact(order.getTotalAmount(), 10L);
        }
        if (!"IRR".equalsIgnoreCase(order.getCurrency())) {
            throw new IllegalArgumentException("unsupported_zarinpal_currency");
        }
        return order.getTotalAmount();
    }

    private record ZarinpalRequest(String authority) {}
    private ZarinpalRequest requestZarinpal(Order order, Product product, Plan plan) {
        if (merchantId == null || merchantId.isBlank()) throw new IllegalStateException("zarinpal_merchant_id_missing");
        String url = zarinpalSandbox ? "https://sandbox.zarinpal.com/pg/v4/payment/request.json" : "https://payment.zarinpal.com/pg/v4/payment/request.json";
        try {
            Map<String,Object> data = new LinkedHashMap<>(); data.put("merchant_id", merchantId); data.put("amount", zarinpalAmount(order));
            data.put("currency", "IRR");
            data.put("callback_url", callbackUrl); data.put("description", "Rayler - " + product.getDisplayName() + " / " + plan.getDisplayName());
            User account = users.findById(order.getAccountId()).orElse(null);
            Map<String,Object> metadata = new LinkedHashMap<>(); metadata.put("order_id", order.getExternalId());
            if (account != null && account.getPhone() != null) metadata.put("mobile", account.getPhone());
            if (account != null && account.getEmail() != null) metadata.put("email", account.getEmail());
            data.put("metadata", metadata);
            String payload = json.writeValueAsString(Map.of("data", data));
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(15))
                    .header("Content-Type", "application/json").header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            HttpResponse<String> result = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = json.readTree(result.body()); JsonNode response = root.path("data");
            int code = response.path("code").asInt(-1); String authority = response.path("authority").asText(null);
            if (result.statusCode() / 100 != 2 || !ZARINPAL_OK_CODES.contains(code) || authority == null || authority.isBlank())
                throw new IllegalStateException("zarinpal_request_failed_" + code);
            return new ZarinpalRequest(authority);
        } catch (IllegalStateException e) { throw e; }
        catch (Exception e) { throw new IllegalStateException("zarinpal_request_failed", e); }
    }

    @Transactional
    public Map<String,Object> verifyPayment(String authority, String status) {
        Payment payment = payments.findFirstByProviderAndProviderAuthorityForUpdate("zarinpal", authority)
                .or(() -> payments.findFirstByProviderAndProviderAuthorityForUpdate("mock", authority))
                .orElse(null);
        if (payment == null) return Map.of("ok", false, "error", "payment_not_found");
        Order order = orders.findByIdForUpdate(payment.getOrderId())
                .orElseThrow(() -> new NotFoundException("order_not_found"));
        if ("paid".equals(order.getStatus())) return Map.of("ok", true, "order_id", order.getExternalId(), "message", "payment_already_verified");
        if ("failed".equals(order.getStatus())) {
            return Map.of("ok", false, "error", "order_payment_already_cancelled");
        }

        boolean providerConfirmed = false;
        if ("mock".equals(payment.getProvider())) {
            if (!(debug && mockEnabled && !zarinpalEnabled)) return Map.of("ok", false, "error", "mock_payment_disabled");
            providerConfirmed = "OK".equalsIgnoreCase(status);
        } else if ("zarinpal".equals(payment.getProvider())) {
            try {
                // Never trust the browser callback status. Even a NOK callback is
                // reconciled against the gateway before changing the order state.
                verifyZarinpal(payment);
                providerConfirmed = true;
            } catch (PaymentNotConfirmedException rejected) {
                if ("OK".equalsIgnoreCase(status)) throw rejected;
                // A provider-confirmed rejection plus a non-OK callback is a real
                // cancellation. Temporary gateway/network failures are propagated.
            }
        } else {
            return Map.of("ok", false, "error", "unsupported_payment_provider");
        }

        if (!providerConfirmed) {
            payment.setStatus("failed"); payment.setFailureCode("payment_cancelled"); payments.save(payment);
            order.setStatus("failed"); orders.save(order);
            discountService.releaseReservation(order.getDiscountCode());
            return Map.of("ok", false, "error", "payment_cancelled");
        }
        payment.setStatus("paid"); payment.setVerifiedAt(Instant.now()); payment.setPaidAt(Instant.now()); payments.save(payment);
        order.setStatus("paid"); order.setPaidAt(Instant.now()); orders.save(order);
        referrals.onPaidOrder(order);
        arena.onPaidOrder(order.getAccountId(), order.getTotalAmount(), order.getExternalId());
        // The discount redemption was reserved atomically during checkout.
        // Successful verification keeps that reservation as a consumed use.
        fulfill(order);
        notifications.create(order.getAccountId(), "purchase", "خرید با موفقیت ثبت شد",
                "سفارش " + order.getExternalId() + " با موفقیت پرداخت شد و دسترسی‌های خریداری‌شده آماده هستند.",
                "/account/orders", "purchase-paid:" + order.getId());
        // Preserve the cart while payment is pending/cancelled. Clear it only after
        // the provider has verified payment and every purchased unit was delivered.
        clearPurchasedCart(order);
        return Map.of("ok", true, "order_id", order.getExternalId(), "message", "payment_verified");
    }

    /**
     * Release abandoned coupon reservations after 24 hours. The Payment row is
     * locked before the Order row, matching verifyPayment() lock order so a late
     * callback cannot race with expiry or deliver a second set of licenses.
     */
    @Scheduled(fixedDelayString = "${rayler.payment.pending-expiry-scan-ms:900000}")
    @Transactional
    public void expireStalePendingPayments() {
        long timeoutHours = Math.max(1L, Math.min(pendingOrderTimeoutHours, 168L));
        Instant cutoff = Instant.now().minus(java.time.Duration.ofHours(timeoutHours));
        List<Order> candidates = orders.findByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(
                "pending", cutoff, PageRequest.of(0, 200));
        for (Order candidate : candidates) {
            List<Payment> paymentRows = payments.findByOrderIdForUpdate(candidate.getId());
            if (paymentRows.isEmpty()) continue;
            Payment payment = paymentRows.get(0);
            Order order = orders.findByIdForUpdate(candidate.getId()).orElse(null);
            if (order == null || !"pending".equals(order.getStatus())) continue;
            if ("paid".equalsIgnoreCase(payment.getStatus())) continue;

            if ("zarinpal".equals(payment.getProvider())) {
                try {
                    // Reconcile with the gateway before releasing a coupon reservation:
                    // a delayed callback must never turn an actually-paid order into failure.
                    verifyZarinpal(payment);
                    Instant paidAt = Instant.now();
                    payment.setStatus("paid"); payment.setVerifiedAt(paidAt); payment.setPaidAt(paidAt);
                    payments.save(payment);
                    order.setStatus("paid"); order.setPaidAt(paidAt); orders.save(order);
                    referrals.onPaidOrder(order);
                    arena.onPaidOrder(order.getAccountId(), order.getTotalAmount(), order.getExternalId());
                    fulfill(order);
                    notifications.create(order.getAccountId(), "purchase", "خرید با موفقیت ثبت شد",
                            "سفارش " + order.getExternalId() + " با موفقیت پرداخت شد و دسترسی‌های خریداری‌شده آماده هستند.",
                            "/account/orders", "purchase-paid:" + order.getId());
                    clearPurchasedCart(order);
                    continue;
                } catch (PaymentGatewayUnavailableException unavailable) {
                    // Keep both order and coupon reservation pending; retry next scan.
                    continue;
                } catch (PaymentNotConfirmedException notPaid) {
                    // Gateway explicitly says the authority was not paid/verified.
                }
            } else if (!"mock".equals(payment.getProvider())) {
                // Unknown providers require an explicit reconciliation adapter.
                continue;
            }

            payment.setStatus("expired");
            payment.setFailureCode("payment_timeout");
            payments.save(payment);
            order.setStatus("failed");
            orders.save(order);
            discountService.releaseReservation(order.getDiscountCode());
        }
    }

    private void verifyZarinpal(Payment payment) {
        String url = zarinpalSandbox ? "https://sandbox.zarinpal.com/pg/v4/payment/verify.json" : "https://payment.zarinpal.com/pg/v4/payment/verify.json";
        try {
            Map<String,Object> data = new LinkedHashMap<>();
            data.put("merchant_id", merchantId);
            // New Zarinpal payments are stored in IRR. Legacy pending IRT payments
            // created before the currency normalization must be converted at verify time.
            long verifyAmount = payment.getAmountMinor();
            if ("IRT".equalsIgnoreCase(payment.getCurrency())) {
                verifyAmount = Math.multiplyExact(verifyAmount, 10L);
            } else if (!"IRR".equalsIgnoreCase(payment.getCurrency())) {
                throw new IllegalStateException("unsupported_zarinpal_payment_currency");
            }
            data.put("amount", verifyAmount);
            data.put("authority", payment.getProviderAuthority());
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(java.time.Duration.ofSeconds(15))
                    .header("Content-Type", "application/json").header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("data", data)))).build();
            HttpResponse<String> res = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
            int code = json.readTree(res.body()).path("data").path("code").asInt(-1);
            if (res.statusCode() / 100 != 2) {
                throw new PaymentGatewayUnavailableException("payment_gateway_http_" + res.statusCode());
            }
            if (!ZARINPAL_OK_CODES.contains(code)) {
                throw new PaymentNotConfirmedException("payment_verification_rejected_" + code);
            }
        } catch (PaymentNotConfirmedException | PaymentGatewayUnavailableException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new PaymentGatewayUnavailableException("payment_verification_unavailable", ex);
        }
    }

    private static final class PaymentNotConfirmedException extends RuntimeException {
        private PaymentNotConfirmedException(String message) { super(message); }
    }

    private static final class PaymentGatewayUnavailableException extends RuntimeException {
        private PaymentGatewayUnavailableException(String message) { super(message); }
        private PaymentGatewayUnavailableException(String message, Throwable cause) { super(message, cause); }
    }

    private void fulfill(Order order) {
        User owner = users.findById(order.getAccountId()).orElseThrow(() -> new NotFoundException("user_not_found"));
        for (OrderItem item : items.findByOrderId(order.getId())) {
            int quantity = Math.max(1, Math.min(item.getQuantity(), 100));
            for (int unit = 1; unit <= quantity; unit++) {
                if (deliveries.existsByOrderItemIdAndUnitIndex(item.getId(), unit)) continue;
                Map<String,Object> body = new LinkedHashMap<>(); body.put("productId", item.getProductId()); body.put("planId", item.getPlanId());
                body.put("ownerUserId", owner.getUserId()); body.put("seatLimit", item.getSeatQuantity());
                body.put("maxHwid", 1); body.put("source", "purchase"); body.put("note", "order_id=" + order.getId() + ";unit=" + unit);
                if (item.getDurationSeconds() != null) body.put("expiresAt", Instant.now().plusSeconds(item.getDurationSeconds()).toString());
                Map<String,Object> created = licenses.adminCreate(body, "payment");
                String rawKey = String.valueOf(created.get("licenseKey"));
                // adminCreate returns "id" = the external UUID string; the numeric
                // primary key lives under "database_id". Parsing the external id
                // as a Long always threw NumberFormatException and rolled back the
                // whole payment verification.
                Object dbId = created.get("database_id");
                Long licenseId = (dbId instanceof Number number)
                        ? number.longValue()
                        : Long.valueOf(String.valueOf(dbId));
                deliveries.save(LicenseKeyDelivery.builder().orderItemId(item.getId()).unitIndex(unit).licenseId(licenseId)
                        .orderId(order.getId()).accountId(order.getAccountId())
                        .encryptedKey(encrypt(rawKey, order.getId(), item.getId(), licenseId, order.getAccountId())).build());
            }
        }
    }

    public Map<String,Object> getOrderLicenseKeys(Long accountId, String orderIdentifier) {
        Order order;
        try { order = orders.findById(Long.valueOf(orderIdentifier)).orElse(null); }
        catch (NumberFormatException ignored) { order = null; }
        if (order == null) order = orders.findByExternalId(orderIdentifier).orElseThrow(() -> new NotFoundException("order_not_found"));
        return getOrderLicenseKeys(accountId, order.getId());
    }

    public Map<String,Object> getOrderLicenseKeys(Long accountId, Long orderId) {
        Order order = orders.findById(orderId).orElseThrow(() -> new NotFoundException("order_not_found"));
        if (!order.getAccountId().equals(accountId)) throw new ForbiddenException("order_access_denied");
        if (!"paid".equals(order.getStatus())) throw new IllegalStateException("order_not_paid");
        List<LicenseKeyDelivery> rows = deliveries.findByOrderIdAndAccountId(orderId, accountId);
        if (rows.isEmpty()) throw new IllegalStateException("license_delivery_not_available");
        List<Map<String,Object>> values = rows.stream().map(d -> {
            var license = licenses.findByDatabaseId(d.getLicenseId());
            Map<String,Object> x = new LinkedHashMap<>(); x.put("license_id", license == null ? String.valueOf(d.getLicenseId()) : license.getExternalId());
            x.put("database_id", d.getLicenseId());
            x.put("license_key", decrypt(d.getEncryptedKey(), orderId, d.getOrderItemId(), d.getLicenseId(), accountId));
            return x;
        }).toList();
        Map<String,Object> out = new LinkedHashMap<>(); out.put("ok",true); out.put("order_id",order.getExternalId()); out.put("database_id",orderId); out.put("licenses",values); return out;
    }

    @Transactional(readOnly = true)
    public Map<String,Object> myOrders(Long accountId, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        int safeOffset = Math.max(0, offset);
        Page<Order> ordersPage = orders.findByAccountId(
                accountId,
                PageRequest.of(safeOffset / safeLimit, safeLimit, Sort.by(Sort.Direction.DESC, "createdAt"))
        );
        List<Map<String,Object>> page = ordersPage.getContent().stream().map(order -> {
            List<Map<String,Object>> orderItems = items.findByOrderId(order.getId()).stream().map(item -> {
                Product product = products.findById(item.getProductId()).orElse(null);
                Plan plan = plans.findById(item.getPlanId()).orElse(null);
                Map<String,Object> row = new LinkedHashMap<>();
                row.put("id", item.getExternalId());
                row.put("product_id", product == null ? String.valueOf(item.getProductId()) : product.getCode());
                row.put("product_name", product == null ? null : product.getDisplayName());
                row.put("plan_key", item.getPlanKeySnapshot());
                row.put("plan_name", plan == null ? item.getPlanKeySnapshot() : plan.getDisplayName());
                row.put("price_amount", item.getPriceAmount());
                row.put("currency", item.getCurrency());
                row.put("seats", item.getSeatQuantity());
                row.put("quantity", item.getQuantity());
                return row;
            }).toList();
            Map<String,Object> row = new LinkedHashMap<>();
            row.put("id", order.getExternalId());
            row.put("database_id", order.getId());
            row.put("status", order.getStatus());
            row.put("currency", order.getCurrency());
            row.put("total_amount", order.getTotalAmount());
            row.put("created_at", order.getCreatedAt() == null ? null : order.getCreatedAt().toString());
            row.put("paid_at", order.getPaidAt() == null ? null : order.getPaidAt().toString());
            row.put("items", orderItems);
            return row;
        }).toList();
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("items", page);
        result.put("total", ordersPage.getTotalElements());
        result.put("limit", safeLimit);
        result.put("offset", safeOffset);
        return result;
    }

    public Map<String,Object> adminOrders(String status, String accountIdentifier, int limit, int offset) {
        Long accountId = null;
        if (accountIdentifier != null && !accountIdentifier.isBlank()) {
            try { accountId = Long.valueOf(accountIdentifier); }
            catch (NumberFormatException ignored) { accountId = users.findByExternalId(accountIdentifier).map(User::getUserId).orElse(-1L); }
        }
        int safeLimit = Math.max(1, Math.min(limit, 200));
        int safeOffset = Math.max(0, offset);
        Page<Order> ordersPage = orders.searchAdminOrders(
                status == null || status.isBlank() ? null : status.trim(),
                accountId,
                PageRequest.of(safeOffset / safeLimit, safeLimit, Sort.by(Sort.Direction.DESC, "createdAt"))
        );
        List<Map<String,Object>> page = ordersPage.getContent().stream().map(o -> {
            User account = users.findById(o.getAccountId()).orElse(null);
            List<Map<String,Object>> orderItems = items.findByOrderId(o.getId()).stream().map(i -> {
                Product product = products.findById(i.getProductId()).orElse(null);
                Map<String,Object> item = new LinkedHashMap<>();
                item.put("id", i.getExternalId()); item.put("database_id", i.getId());
                item.put("product_id", product == null ? String.valueOf(i.getProductId()) : product.getCode());
                item.put("plan_id", plans.findById(i.getPlanId()).map(Plan::getExternalId).orElse(String.valueOf(i.getPlanId())));
                item.put("plan_database_id", i.getPlanId()); item.put("plan_key", i.getPlanKeySnapshot());
                item.put("price_amount", i.getPriceAmount()); item.put("currency", i.getCurrency());
                item.put("seats", i.getSeatQuantity()); item.put("quantity", i.getQuantity()); item.put("duration_seconds", i.getDurationSeconds());
                item.put("features", parseFeatures(i.getFeaturesJson()));
                return item;
            }).toList();
            List<Map<String,Object>> paymentRows = payments.findByOrderId(o.getId()).stream().map(p -> {
                Map<String,Object> payment = new LinkedHashMap<>();
                payment.put("id", p.getExternalId()); payment.put("database_id", p.getId()); payment.put("provider", p.getProvider());
                payment.put("status", p.getStatus()); payment.put("amount_minor", p.getAmountMinor());
                payment.put("currency", p.getCurrency()); payment.put("failure_code", p.getFailureCode());
                payment.put("created_at", p.getCreatedAt() == null ? null : p.getCreatedAt().toString());
                payment.put("paid_at", p.getPaidAt() == null ? null : p.getPaidAt().toString());
                return payment;
            }).toList();
            Map<String,Object> row = new LinkedHashMap<>();
            row.put("id", o.getExternalId()); row.put("database_id", o.getId());
            row.put("account_id", account == null ? String.valueOf(o.getAccountId()) : account.getExternalId());
            row.put("account_email", account == null ? null : account.getEmail());
            row.put("account_phone", account == null ? null : account.getPhone());
            row.put("status", o.getStatus()); row.put("total_amount", o.getTotalAmount());
            row.put("currency", o.getCurrency());
            row.put("created_at", o.getCreatedAt() == null ? null : o.getCreatedAt().toString());
            row.put("paid_at", o.getPaidAt() == null ? null : o.getPaidAt().toString());
            row.put("items", orderItems); row.put("payments", paymentRows);
            return row;
        }).toList();
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("total", ordersPage.getTotalElements()); result.put("limit", safeLimit); result.put("offset", safeOffset);
        result.put("items", page);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String,Object> adminOrderStats() {
        Map<String,Object> stats = new LinkedHashMap<>();
        stats.put("total", orders.count());
        stats.put("paid", orders.countByStatus("paid"));
        stats.put("pending", orders.countByStatus("pending"));
        stats.put("failed", orders.countByStatus("failed"));
        return stats;
    }

    private Object parseFeatures(String value) {
        if (value == null || value.isBlank()) return List.of();
        try {
            return json.readValue(value, new tools.jackson.core.type.TypeReference<List<String>>() {});
        } catch (Exception ignored) {
            return List.of(value);
        }
    }

    private String encrypt(String raw, Long orderId, Long itemId, Long licenseId, Long accountId) {
        try {
            byte[] nonce = new byte[12]; random.nextBytes(nonce); byte[] aad = aad(orderId,itemId,licenseId,accountId);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(deliveryKey(),"AES"),new GCMParameterSpec(128,nonce));cipher.updateAAD(aad);
            byte[] encrypted=cipher.doFinal(raw.getBytes(StandardCharsets.UTF_8));byte[] output=new byte[nonce.length+encrypted.length];
            System.arraycopy(nonce,0,output,0,nonce.length);System.arraycopy(encrypted,0,output,nonce.length,encrypted.length);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(output);
        } catch(Exception e){throw new IllegalStateException("license_delivery_encryption_failed",e);}
    }
    private String decrypt(String value, Long orderId, Long itemId, Long licenseId, Long accountId) {
        try {
            byte[] in=Base64.getUrlDecoder().decode(value);byte[] nonce=Arrays.copyOfRange(in,0,12);byte[] data=Arrays.copyOfRange(in,12,in.length);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(deliveryKey(),"AES"),new GCMParameterSpec(128,nonce));cipher.updateAAD(aad(orderId,itemId,licenseId,accountId));
            return new String(cipher.doFinal(data),StandardCharsets.UTF_8);
        } catch(Exception e){throw new IllegalStateException("license_delivery_decryption_failed",e);}
    }
    private byte[] deliveryKey() throws Exception {
        if (deliverySecret == null || deliverySecret.length() < 32 || deliverySecret.toLowerCase(Locale.ROOT).contains("change_me"))
            throw new IllegalStateException("strong_rayler_payment_delivery_secret_required");
        Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(deliverySecret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        return mac.doFinal("rayler-license-key-delivery-v1".getBytes(StandardCharsets.UTF_8));
    }
    private byte[] aad(Long orderId,Long itemId,Long licenseId,Long accountId){return ("{\"order_id\":\""+orderId+"\",\"order_item_id\":\""+itemId+"\",\"license_id\":\""+licenseId+"\",\"account_id\":\""+accountId+"\"}").getBytes(StandardCharsets.UTF_8);}
    private static String str(Object a,Object b){Object v=a==null?b:a;return v==null?null:String.valueOf(v).trim();}

    private void clearPurchasedCart(Order order) {
        carts.findByUserId(order.getAccountId()).ifPresent(cart -> {
            for (OrderItem purchased : items.findByOrderId(order.getId())) {
                if (purchased.getCartItemId() == null) continue;
                cartItems.findById(purchased.getCartItemId())
                        .filter(cartLine -> cartLine.getCartId().equals(cart.getId()))
                        .ifPresent(cartLine -> {
                            int remaining = cartLine.getQuantity() - Math.max(1, purchased.getQuantity());
                            if (remaining > 0) { cartLine.setQuantity(remaining); cartItems.save(cartLine); }
                            else cartItems.delete(cartLine);
                        });
            }
        });
    }

}
