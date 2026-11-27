package com.rayler.wallet;

import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.domain.wallet.WalletTopup;
import com.rayler.domain.wallet.WalletTopupRepository;
import com.rayler.domain.wallet.WalletTransaction;
import com.rayler.domain.wallet.WalletTransactionRepository;
import com.rayler.notification.NotificationService;
import com.rayler.security.CurrentUser;
import ir.mira.cache.Cache;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Wallet engine: gateway top-ups, atomic debits for checkout, withdrawals that
 * automatically open a billing ticket, and the admin ledger.
 */
@Service
public class WalletService {

    private static final Set<Integer> ZARINPAL_OK_CODES = Set.of(100, 101);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final UserRepository users;
    private final WalletTransactionRepository transactions;
    private final WalletTopupRepository topups;
    private final NotificationService notifications;
    private final CurrentUser current;
    private final Cache cache;
    private final com.rayler.support.SupportService ticketSupport;
    private final JsonMapper json = new JsonMapper();

    @Value("${rayler.payment.zarinpal-enabled:false}")
    private boolean zarinpalEnabled;
    @Value("${rayler.payment.zarinpal-sandbox:true}")
    private boolean zarinpalSandbox;
    @Value("${rayler.payment.zarinpal-merchant-id:}")
    private String merchantId;
    @Value("${rayler.payment.callback-url:http://localhost:8000/v1/payment/callback}")
    private String callbackUrl;
    @Value("${rayler.payment.mock-enabled:false}")
    private boolean mockEnabled;
    @Value("${rayler.payment.debug:false}")
    private boolean debug;
    @Value("${rayler.wallet.min-withdraw-rials:100000}")
    private long minWithdrawRials;
    @Value("${rayler.wallet.min-topup-rials:50000}")
    private long minTopupRials;

    public WalletService(UserRepository users, WalletTransactionRepository transactions,
                         WalletTopupRepository topups, NotificationService notifications,
                         CurrentUser current, Cache cache,
                         com.rayler.support.SupportService ticketSupport) {
        this.users = users; this.transactions = transactions; this.topups = topups;
        this.notifications = notifications; this.current = current; this.cache = cache;
        this.ticketSupport = ticketSupport;
    }

    // ------------------------------------------------------------------
    // Balance + ledger
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Map<String, Object> overview(Long userId) {
        User user = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("balance", user.getWalletBalance());
        m.put("currency", "IRR");
        m.put("min_withdraw", minWithdrawRials);
        m.put("min_topup", minTopupRials);
        List<Map<String, Object>> items = transactions.latestForUser(userId, PageRequest.of(0, 30))
                .stream().map(this::map).toList();
        m.put("transactions", items);
        m.put("total", transactions.countByUserId(userId));
        return m;
    }

    // ------------------------------------------------------------------
    // Top-up (charge) flow
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> charge(Long userId, Map<String, Object> body) {
        long amount = parseAmount(body.get("amount"));
        if (amount < minTopupRials) throw new IllegalArgumentException("wallet_topup_too_small");
        if (amount > 500_000_000_000L) throw new IllegalArgumentException("wallet_topup_too_large");

        WalletTopup topup = topups.save(WalletTopup.builder()
                .userId(userId).amount(amount).currency("IRR").status("pending")
                .provider(zarinpalEnabled ? "zarinpal" : (mockEnabled && debug ? "mock" : "none"))
                .build());

        String paymentUrl;
        if (zarinpalEnabled) {
            String authority = requestZarinpal(topup);
            topup.setProviderAuthority(authority);
            topups.save(topup);
            String start = zarinpalSandbox ? "https://sandbox.zarinpal.com/pg/StartPay/" : "https://www.zarinpal.com/pg/StartPay/";
            paymentUrl = start + authority;
        } else if (mockEnabled && debug) {
            String authority = "MOCKW-" + randomCode(12);
            topup.setProviderAuthority(authority);
            topups.save(topup);
            paymentUrl = callbackUrl.replace("/v1/payment/callback", "/v1/payment/mock-callback") + "?authority=" + authority + "&wallet=1";
        } else {
            throw new IllegalStateException("payment_provider_not_configured");
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("topup_id", topup.getExternalId());
        m.put("amount", amount);
        m.put("payment_url", paymentUrl);
        return m;
    }

    /** Gateway callback: verify + credit the wallet exactly once. */
    @Transactional
    public Map<String, Object> verifyTopup(String authority, String status) {
        WalletTopup topup = topups.findByProviderAuthority(authority).orElse(null);
        if (topup == null) return Map.of("ok", false, "error", "topup_not_found");
        if ("paid".equals(topup.getStatus())) return Map.of("ok", true, "message", "topup_already_verified");
        if ("failed".equals(topup.getStatus())) return Map.of("ok", false, "error", "topup_already_failed");

        boolean confirmed;
        if ("mock".equals(topup.getProvider())) {
            confirmed = "OK".equalsIgnoreCase(status);
        } else {
            try {
                verifyZarinpal(topup);
                confirmed = true;
            } catch (PaymentNotConfirmedException e) {
                confirmed = false;
            }
        }
        if (!confirmed) {
            topup.setStatus("failed");
            topups.save(topup);
            return Map.of("ok", false, "error", "topup_cancelled");
        }
        credit(topup.getUserId(), topup.getAmount(), "charge", "topup", topup.getExternalId(),
                "شارژ کیف پول از طریق درگاه پرداخت");
        topup.setStatus("paid");
        topup.setPaidAt(Instant.now());
        topups.save(topup);
        notifications.create(topup.getUserId(), "wallet", "کیف پول شارژ شد",
                "مبلغ " + topup.getAmount() + " ریال به کیف پول شما اضافه شد.",
                "/account/wallet", "wallet-topup:" + topup.getId());
        return Map.of("ok", true, "amount", topup.getAmount());
    }

    // ------------------------------------------------------------------
    // Debits
    // ------------------------------------------------------------------

    /**
     * Atomically debit the wallet (used by checkout). Fails cleanly when the
     * balance is insufficient - the caller then falls back to the gateway.
     */
    @Transactional
    public boolean tryDebit(Long userId, long amount, String referenceType, String referenceId) {
        if (amount <= 0) return true;
        User user = users.findByIdForUpdate(userId).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        if (user.getWalletBalance() < amount) return false;
        user.setWalletBalance(user.getWalletBalance() - amount);
        users.save(user);
        transactions.save(WalletTransaction.builder()
                .userId(userId).type("purchase").status("completed").amount(amount)
                .description("پرداخت سفارش از کیف پول")
                .referenceType(referenceType).referenceId(referenceId)
                .completedAt(Instant.now())
                .build());
        return true;
    }

    // ------------------------------------------------------------------
    // Withdrawal (auto-creates a billing ticket)
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> withdraw(Long userId, Map<String, Object> body) {
        User user = users.findByIdForUpdate(userId).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        long amount = parseAmount(body.get("amount"));
        String note = body.get("note") == null ? "" : String.valueOf(body.get("note")).trim();
        if (note.length() > 300) note = note.substring(0, 300);
        if (amount < minWithdrawRials) throw new IllegalArgumentException("wallet_withdraw_too_small");
        if (user.getWalletBalance() < amount) throw new IllegalArgumentException("wallet_insufficient_balance");

        // Hold the funds immediately; released automatically if the request is rejected.
        user.setWalletBalance(user.getWalletBalance() - amount);
        users.save(user);

        WalletTransaction tx = transactions.save(WalletTransaction.builder()
                .userId(userId).type("withdrawal").status("pending").amount(amount)
                .description(note.isBlank() ? "درخواست برداشت از کیف پول" : note)
                .completedAt(null)
                .build());

        // Auto-open a billing ticket so the finance staff processes the transfer.
        Map<String, Object> ticketBody = new LinkedHashMap<>();
        ticketBody.put("subject", "درخواست برداشت از کیف پول");
        ticketBody.put("department", "billing");
        ticketBody.put("body", "درخواست برداشت مبلغ " + amount + " ریال از کیف پول.\n"
                + (note.isBlank() ? "" : "توضیح کاربر: " + note + "\n")
                + "شناسه تراکنش: " + tx.getExternalId());
        try {
            Map<String, Object> ticket = ticketSupport.create(userId, ticketBody, null);
            tx.setReferenceType("ticket");
            tx.setReferenceId(String.valueOf(ticket.getOrDefault("ticket_number", ticket.get("id"))));
            transactions.save(tx);
        } catch (RuntimeException e) {
            // Roll the funds back if the ticket could not be created.
            user.setWalletBalance(user.getWalletBalance() + amount);
            users.save(user);
            transactions.delete(tx);
            throw new IllegalArgumentException("wallet_withdraw_ticket_failed");
        }
        notifications.create(userId, "wallet", "درخواست برداشت ثبت شد",
                "درخواست برداشت " + amount + " ریال ثبت شد و پس از بررسی انجام می‌شود.",
                "/account/wallet", "wallet-withdraw:" + tx.getId());
        return Map.of("ok", true, "transaction_id", tx.getExternalId(), "amount", amount);
    }

    // ------------------------------------------------------------------
    // Admin operations
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> adminAdjust(Long adminId, Map<String, Object> body) {
        Long userId = resolveUserId(body.get("user_id"));
        long amount = parseAmount(body.get("amount"));
        String note = body.get("note") == null ? "تعدیل دستی توسط ادمین" : String.valueOf(body.get("note")).trim();
        if (note.length() > 300) note = note.substring(0, 300);
        if (amount == 0) throw new IllegalArgumentException("wallet_adjust_zero");
        if (amount > 0) {
            credit(userId, amount, "admin_adjust", "admin", String.valueOf(adminId), note);
        } else {
            User user = users.findByIdForUpdate(userId).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
            if (user.getWalletBalance() < -amount) throw new IllegalArgumentException("wallet_insufficient_balance");
            user.setWalletBalance(user.getWalletBalance() + amount);
            users.save(user);
            transactions.save(WalletTransaction.builder()
                    .userId(userId).type("admin_adjust").status("completed").amount(-amount)
                    .description(note).referenceType("admin").referenceId(String.valueOf(adminId))
                    .createdByAdminId(adminId).completedAt(Instant.now())
                    .build());
        }
        notifications.create(userId, "wallet", "تغییر موجودی کیف پول",
                (amount > 0 ? "مبلغ " + amount + " ریال به کیف پول شما اضافه شد." : "مبلغ " + (-amount) + " ریال از کیف پول شما کسر شد.")
                        + " (" + note + ")",
                "/account/wallet", "wallet-adjust:" + adminId + ":" + System.nanoTime());
        return overview(userId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> adminTransactions(String q, String type, String status, int page, int size) {
        String safeType = type == null || type.isBlank() ? null : type.trim();
        String safeStatus = status == null || status.isBlank() ? null : status.trim();
        Page<WalletTransaction> data = transactions.adminSearch(safeType, safeStatus,
                PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50))));
        List<Map<String, Object>> items = data.getContent().stream()
                .map(tx -> mapWithUser(tx, q))
                .filter(java.util.Objects::nonNull)
                .toList();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("items", items);
        m.put("total", data.getTotalElements());
        m.put("page", data.getNumber());
        m.put("size", data.getSize());
        return m;
    }

    private Map<String, Object> mapWithUser(WalletTransaction tx, String q) {
        Map<String, Object> m = map(tx);
        User u = users.findById(tx.getUserId()).orElse(null);
        if (u != null) {
            Map<String, Object> user = new LinkedHashMap<>();
            user.put("id", u.getExternalId());
            user.put("database_id", u.getUserId());
            user.put("username", u.getUsername());
            user.put("display_name", u.getDisplayName());
            user.put("avatar_url", u.getAvatarUrl());
            user.put("phone", u.getPhone());
            m.put("user", user);
            if (q != null && !q.isBlank()) {
                String needle = q.trim().toLowerCase();
                boolean matches = String.valueOf(u.getUsername()).toLowerCase().contains(needle)
                        || String.valueOf(u.getDisplayName() == null ? "" : u.getDisplayName()).toLowerCase().contains(needle)
                        || String.valueOf(u.getPhone() == null ? "" : u.getPhone()).contains(needle)
                        || String.valueOf(m.get("reference_id")).contains(needle);
                if (!matches) return null;
            }
        }
        return m;
    }

    @Transactional
    public Map<String, Object> completeWithdrawal(Long adminId, String transactionExternalId) {
        WalletTransaction tx = transactions.findByExternalId(transactionExternalId)
                .orElseThrow(() -> new IllegalArgumentException("transaction_not_found"));
        if (!"withdrawal".equals(tx.getType()) || !"pending".equals(tx.getStatus())) {
            throw new IllegalArgumentException("transaction_not_pending_withdrawal");
        }
        tx.setStatus("completed");
        tx.setCompletedAt(Instant.now());
        tx.setCreatedByAdminId(adminId);
        transactions.save(tx);
        notifications.create(tx.getUserId(), "wallet", "برداشت انجام شد",
                "درخواست برداشت " + tx.getAmount() + " ریال با موفقیت انجام شد.",
                "/account/wallet", "wallet-withdraw-done:" + tx.getId());
        return map(tx);
    }

    @Transactional
    public Map<String, Object> rejectWithdrawal(Long adminId, String transactionExternalId) {
        WalletTransaction tx = transactions.findByExternalId(transactionExternalId)
                .orElseThrow(() -> new IllegalArgumentException("transaction_not_found"));
        if (!"withdrawal".equals(tx.getType()) || !"pending".equals(tx.getStatus())) {
            throw new IllegalArgumentException("transaction_not_pending_withdrawal");
        }
        // Refund the held amount back to the wallet.
        User user = users.findByIdForUpdate(tx.getUserId()).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        user.setWalletBalance(user.getWalletBalance() + tx.getAmount());
        users.save(user);
        tx.setStatus("cancelled");
        tx.setCompletedAt(Instant.now());
        tx.setCreatedByAdminId(adminId);
        transactions.save(tx);
        notifications.create(tx.getUserId(), "wallet", "درخواست برداشت رد شد",
                "درخواست برداشت " + tx.getAmount() + " ریال رد شد و مبلغ به کیف پول شما برگشت.",
                "/account/wallet", "wallet-withdraw-rejected:" + tx.getId());
        return map(tx);
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private void credit(Long userId, long amount, String type, String referenceType, String referenceId, String description) {
        User user = users.findByIdForUpdate(userId).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        user.setWalletBalance(user.getWalletBalance() + amount);
        users.save(user);
        transactions.save(WalletTransaction.builder()
                .userId(userId).type(type).status("completed").amount(amount)
                .description(description).referenceType(referenceType).referenceId(referenceId)
                .completedAt(Instant.now())
                .build());
    }

    private Long resolveUserId(Object raw) {
        if (raw == null) throw new IllegalArgumentException("user_required");
        String value = String.valueOf(raw).trim();
        try {
            return users.findById(Long.valueOf(value)).orElseThrow(() -> new IllegalArgumentException("user_not_found")).getUserId();
        } catch (NumberFormatException ignored) { }
        return users.findByExternalId(value).orElseThrow(() -> new IllegalArgumentException("user_not_found")).getUserId();
    }

    private static long parseAmount(Object raw) {
        if (raw == null) throw new IllegalArgumentException("amount_required");
        try {
            return Long.parseLong(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("amount_invalid");
        }
    }

    public static String randomCode(int length) {
        StringBuilder code = new StringBuilder(length);
        for (int i = 0; i < length; i++) code.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        return code.toString();
    }

    private String requestZarinpal(WalletTopup topup) {
        if (merchantId == null || merchantId.isBlank()) throw new IllegalStateException("zarinpal_merchant_id_missing");
        String url = zarinpalSandbox ? "https://sandbox.zarinpal.com/pg/v4/payment/request.json" : "https://payment.zarinpal.com/pg/v4/payment/request.json";
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("merchant_id", merchantId);
            data.put("amount", topup.getAmount());
            data.put("currency", "IRR");
            data.put("callback_url", callbackUrl.replace("/v1/payment/callback", "/v1/payment/wallet-callback"));
            data.put("description", "Rayler wallet top-up");
            String payload = json.writeValueAsString(Map.of("data", data));
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json").header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            HttpResponse<String> result = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = json.readTree(result.body());
            JsonNode response = root.path("data");
            int code = response.path("code").asInt(-1);
            String authority = response.path("authority").asText(null);
            if (result.statusCode() / 100 != 2 || !ZARINPAL_OK_CODES.contains(code) || authority == null || authority.isBlank()) {
                throw new IllegalStateException("zarinpal_request_failed_" + code);
            }
            return authority;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("zarinpal_request_failed", e);
        }
    }

    private void verifyZarinpal(WalletTopup topup) {
        String url = zarinpalSandbox ? "https://sandbox.zarinpal.com/pg/v4/payment/verify.json" : "https://payment.zarinpal.com/pg/v4/payment/verify.json";
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("merchant_id", merchantId);
            data.put("amount", topup.getAmount());
            data.put("authority", topup.getProviderAuthority());
            String payload = json.writeValueAsString(Map.of("data", data));
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json").header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            HttpResponse<String> result = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = json.readTree(result.body());
            JsonNode response = root.path("data");
            int code = response.path("code").asInt(-1);
            if (result.statusCode() / 100 != 2 || !ZARINPAL_OK_CODES.contains(code)) {
                throw new PaymentNotConfirmedException("zarinpal_not_paid_" + code);
            }
        } catch (PaymentNotConfirmedException e) {
            throw e;
        } catch (Exception e) {
            throw new PaymentGatewayUnavailableException("zarinpal_verify_failed", e);
        }
    }

    public static class PaymentNotConfirmedException extends RuntimeException {
        public PaymentNotConfirmedException(String message) { super(message); }
    }

    public static class PaymentGatewayUnavailableException extends RuntimeException {
        public PaymentGatewayUnavailableException(String message, Throwable cause) { super(message, cause); }
    }

    private Map<String, Object> map(WalletTransaction tx) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", tx.getExternalId());
        m.put("type", tx.getType());
        m.put("status", tx.getStatus());
        m.put("amount", tx.getAmount());
        m.put("description", tx.getDescription());
        m.put("reference_type", tx.getReferenceType());
        m.put("reference_id", tx.getReferenceId());
        m.put("completed_at", tx.getCompletedAt() == null ? null : tx.getCompletedAt().toString());
        m.put("created_at", tx.getCreatedAt() == null ? null : tx.getCreatedAt().toString());
        return m;
    }
}
