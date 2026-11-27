package com.rayler.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Sends short transactional notifications through an approved SMS.ir Verify template. */
@Component
public final class SmsIrNotificationSender {
    private static final Logger log = LoggerFactory.getLogger(SmsIrNotificationSender.class);
    private static final URI VERIFY_URI = URI.create("https://api.sms.ir/v1/send/verify");
    private static final URI BULK_URI = URI.create("https://api.sms.ir/v1/send/bulk");
    private final JsonMapper json;
    private final HttpClient http;
    private final boolean enabled;
    private final String apiKey;
    private final long templateId;
    private final long lineNumber;
    private final String titleParameter;
    private final String messageParameter;

    public SmsIrNotificationSender(JsonMapper json,
            @Value("${rayler.sms.enabled:false}") boolean enabled,
            @Value("${rayler.sms.api-key:}") String apiKey,
            @Value("${rayler.sms.notification-template-id:0}") long templateId,
            @Value("${rayler.sms.line-number:0}") long lineNumber,
            @Value("${rayler.sms.notification-title-parameter:Title}") String titleParameter,
            @Value("${rayler.sms.notification-message-parameter:Message}") String messageParameter) {
        this.json = json; this.enabled = enabled;
        this.apiKey = apiKey == null ? "" : apiKey.trim(); this.templateId = templateId; this.lineNumber = lineNumber;
        this.titleParameter = safeParameter(titleParameter, "Title");
        this.messageParameter = safeParameter(messageParameter, "Message");
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    }

    public void send(String phone, String title, String body) {
        if (!enabled || apiKey.isBlank() || templateId <= 0) {
            log.debug("SMS notification skipped: notification template is not configured");
            return;
        }
        String mobile = normalize(phone);
        if (mobile == null) {
            log.debug("SMS notification skipped: user phone is not a supported Iranian mobile");
            return;
        }
        try {
            List<Map<String, String>> parameters = new ArrayList<>();
            parameters.add(Map.of("name", titleParameter, "value", shorten(title, 25)));
            parameters.add(Map.of("name", messageParameter, "value", shorten(body, 25)));
            String payload = json.writeValueAsString(Map.of("mobile", mobile, "templateId", templateId, "parameters", parameters));
            HttpRequest request = HttpRequest.newBuilder(VERIFY_URI).timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json").header("Accept", "text/plain")
                    .header("X-API-KEY", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new IllegalStateException("sms_ir_http_error_" + response.statusCode());
            JsonNode result = json.readTree(response.body());
            int status = result.path("status").asInt(0);
            if (status != 1 && status != 200) throw new IllegalStateException("sms_ir_send_failed_" + status);
            log.info("SMS.ir notification template accepted for delivery");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("sms_ir_notification_interrupted", ex);
        } catch (Exception ex) {
            throw new IllegalStateException("sms_ir_notification_failed", ex);
        }
    }

    /** Sends a free-form, titleless notification SMS. Unlike Verify templates, this supports multiline bodies. */
    public void sendText(String phone, String body) {
        if (!enabled || apiKey.isBlank() || lineNumber <= 0) {
            log.debug("SMS notification skipped: free-text SMS line is not configured");
            return;
        }
        String mobile = normalize(phone);
        String message = body == null ? "" : body.trim();
        if (mobile == null || message.isBlank()) {
            log.debug("SMS notification skipped: invalid mobile or empty body");
            return;
        }
        try {
            Map<String, Object> payloadMap = Map.of(
                    "lineNumber", lineNumber,
                    "messageText", message,
                    "mobiles", List.of(mobile)
            );
            String payload = json.writeValueAsString(payloadMap);
            HttpRequest request = HttpRequest.newBuilder(BULK_URI).timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json").header("Accept", "application/json")
                    .header("X-API-KEY", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new IllegalStateException("sms_ir_http_error_" + response.statusCode());
            JsonNode result = json.readTree(response.body());
            int status = result.path("status").asInt(0);
            if (status != 1 && status != 200) throw new IllegalStateException("sms_ir_send_failed_" + status);
            log.info("SMS.ir free-text notification accepted for delivery");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("sms_ir_notification_interrupted", ex);
        } catch (Exception ex) {
            throw new IllegalStateException("sms_ir_notification_failed", ex);
        }
    }

    private static String normalize(String raw) {
        if (raw == null) return null;
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.startsWith("0098")) digits = digits.substring(4);
        else if (digits.startsWith("98") && digits.length() == 12) digits = digits.substring(2);
        else if (digits.length() == 10 && digits.startsWith("9")) digits = "0" + digits;
        return digits.matches("09\\d{9}") ? digits : null;
    }
    private static String shorten(String raw, int max) {
        String value = raw == null ? "" : raw.replaceAll("\\s+", " ").trim();
        return value.length() <= max ? value : value.substring(0, max);
    }
    private static String safeParameter(String raw, String fallback) {
        String value = raw == null ? "" : raw.trim();
        return value.matches("[A-Za-z0-9_]{1,40}") ? value : fallback;
    }
}
