package com.rayler.otp;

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
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** SMS.ir Verify sender. Credentials and template settings are supplied via environment variables. */
@Component
public final class SmsIr implements Otp {
    private static final Logger log = LoggerFactory.getLogger(SmsIr.class);
    private static final URI VERIFY_URI = URI.create("https://api.sms.ir/v1/send/verify");
    private static final Pattern OTP_PATTERN = Pattern.compile("(?<!\\d)(\\d{5})(?!\\d)");

    private final JsonMapper json;
    private final HttpClient http;
    private final boolean enabled;
    private final String apiKey;
    private final long templateId;
    private final String parameterName;

    public SmsIr(
            JsonMapper json,
            @Value("${rayler.sms.enabled:false}") boolean enabled,
            @Value("${rayler.sms.api-key:}") String apiKey,
            @Value("${rayler.sms.template-id:0}") long templateId,
            @Value("${rayler.sms.template-parameter-name:Code}") String parameterName
    ) {
        this.json = json;
        this.enabled = enabled;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.templateId = templateId;
        this.parameterName = parameterName == null || parameterName.isBlank() ? "Code" : parameterName.trim();
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    }

    @Override
    public void send(String phone, String text) {
        if (!enabled) throw new IllegalStateException("sms_provider_not_enabled");
        if (apiKey.isBlank()) throw new IllegalStateException("sms_ir_api_key_missing");
        if (templateId <= 0) throw new IllegalStateException("sms_ir_template_id_missing");
        if (phone == null || !phone.matches("09\\d{9}")) throw new IllegalArgumentException("invalid_sms_mobile");

        Matcher matcher = OTP_PATTERN.matcher(text == null ? "" : text);
        if (!matcher.find()) throw new IllegalArgumentException("otp_code_not_found_for_sms_template");
        String code = matcher.group(1);

        try {
            Map<String, Object> payload = Map.of(
                    "mobile", phone,
                    "templateId", templateId,
                    "parameters", List.of(Map.of("name", parameterName, "value", code))
            );
            String body = json.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder(VERIFY_URI)
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/plain")
                    .header("X-API-KEY", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.error("SMS.ir rejected Verify request; HTTP {}", response.statusCode());
                throw new IllegalStateException("sms_ir_http_error_" + response.statusCode());
            }

            JsonNode root = json.readTree(response.body());
            int providerStatus = root.path("status").asInt(0);
            if (providerStatus != 1) {
                log.error("SMS.ir Verify request failed; provider status {}", providerStatus);
                throw new IllegalStateException("sms_ir_send_failed_" + providerStatus);
            }
            log.info("SMS.ir Verify message accepted for delivery");
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("sms_ir_request_interrupted", e);
        } catch (Exception e) {
            throw new IllegalStateException("sms_ir_send_failed", e);
        }
    }
}
