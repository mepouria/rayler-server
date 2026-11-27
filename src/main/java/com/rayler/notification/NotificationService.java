package com.rayler.notification;

import com.rayler.domain.notification.UserNotification;
import com.rayler.domain.notification.UserNotificationRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.otp.EmailSender;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class NotificationService {
    private final UserNotificationRepository notifications;
    private final UserRepository users;
    private final NotificationStreamService streams;
    private final EmailSender emailSender;
    private final SmsIrNotificationSender smsSender;

    @Value("${rayler.email.smtp.enabled:false}")
    private boolean smtpEnabled;

    public NotificationService(UserNotificationRepository notifications,
                               UserRepository users,
                               NotificationStreamService streams,
                               EmailSender emailSender,
                               SmsIrNotificationSender smsSender) {
        this.notifications = notifications;
        this.users = users;
        this.streams = streams;
        this.emailSender = emailSender;
        this.smsSender = smsSender;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(Long userId, int limit) {
        return list(userId, limit, 0, null);
    }

    /** Paginated list for the notification center (offset based, optional unread filter). */
    @Transactional(readOnly = true)
    public Map<String, Object> list(Long userId, int limit, int offset, Boolean unreadOnly) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        int safeOffset = Math.max(0, offset);
        List<com.rayler.domain.notification.UserNotification> rows = notifications
                .findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, safeOffset + safeLimit));
        List<com.rayler.domain.notification.UserNotification> window =
                rows.subList(Math.min(safeOffset, rows.size()), rows.size());
        if (Boolean.TRUE.equals(unreadOnly)) {
            window = window.stream().filter(n -> n.getReadAt() == null).toList();
        }
        List<Map<String, Object>> items = window.stream().map(this::map).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("unread_count", notifications.countByUserIdAndReadAtIsNull(userId));
        result.put("has_more", rows.size() > Math.min(safeOffset + safeLimit, rows.size()) || rows.size() == safeOffset + safeLimit);
        result.put("offset", safeOffset);
        result.put("limit", safeLimit);
        return result;
    }

    @Transactional
    public Map<String, Object> markRead(Long userId, String externalId) {
        UserNotification item = notifications.findByExternalIdAndUserId(externalId, userId)
                .orElseThrow(() -> new IllegalArgumentException("notification_not_found"));
        if (item.getReadAt() == null) {
            item.setReadAt(Instant.now());
            notifications.save(item);
        }
        return map(item);
    }

    @Transactional
    public Map<String, Object> markAllRead(Long userId) {
        int changed = notifications.markAllReadByUserId(userId, Instant.now());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("updated", changed);
        result.put("unread_count", 0);
        return result;
    }

    @Transactional
    public Map<String, Object> preferences(Long userId, Boolean emailEnabled, Boolean smsEnabled) {
        User user = users.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("user_not_found"));

        if (emailEnabled != null) user.setEmailNotificationsEnabled(emailEnabled);
        if (smsEnabled != null) user.setSmsNotificationsEnabled(smsEnabled);
        if (emailEnabled != null || smsEnabled != null) users.save(user);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("email_enabled", user.isEmailNotificationsEnabled());
        result.put("sms_enabled", user.isSmsNotificationsEnabled());
        result.put("in_app_enabled", true);
        return result;
    }

    @Transactional
    public Map<String, Object> send(Long userId, String type, String title, String body,
                                    String actionUrl, boolean optionalChannels) {
        return sendWithChannels(userId, type, title, body, actionUrl, optionalChannels, optionalChannels);
    }

    @Transactional
    public Map<String, Object> sendWithChannels(Long userId, String type, String title, String body,
                                                String actionUrl, boolean emailDelivery, boolean smsDelivery) {
        User user = users.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        UserNotification saved = persist(userId, type, title, body, actionUrl, null);
        Map<String, Object> payload = map(saved);
        deliverOptionalChannels(user, saved.getTitle(), saved.getBody(), emailDelivery, smsDelivery, null);
        return payload;
    }

    @Transactional
    public Map<String, Object> sendToIdentifier(String identifier, String type, String title,
                                                String body, String actionUrl, boolean emailDelivery) {
        return sendToIdentifier(identifier, type, title, body, actionUrl, emailDelivery, false);
    }

    @Transactional
    public Map<String, Object> sendToIdentifier(String identifier, String type, String title,
                                                String body, String actionUrl,
                                                boolean emailDelivery, boolean smsDelivery) {
        if (identifier == null || identifier.isBlank()) {
            throw new IllegalArgumentException("notification_user_required");
        }

        User user = resolveUser(identifier.trim());
        if (user == null) throw new IllegalArgumentException("user_not_found");

        UserNotification saved = persist(user.getUserId(), type, title, body, actionUrl, null);
        deliverOptionalChannels(user, saved.getTitle(), saved.getBody(), emailDelivery, smsDelivery, null);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("notification", map(saved));
        return result;
    }

    @Transactional
    public Map<String, Object> sendOnce(Long userId, String type, String title, String body,
                                       String actionUrl, boolean emailDelivery, String dedupeKey) {
        if (dedupeKey == null || dedupeKey.isBlank() || dedupeKey.length() > 160) {
            throw new IllegalArgumentException("notification_dedupe_key_invalid");
        }
        if (notifications.existsByDedupeKey(dedupeKey)) {
            return Map.of("ok", true, "duplicate", true);
        }

        User user = users.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        UserNotification saved = persist(userId, type, title, body, actionUrl, dedupeKey);
        deliverOptionalChannels(user, saved.getTitle(), saved.getBody(), emailDelivery, true, null);
        return map(saved);
    }

    @Transactional
    public Map<String, Object> broadcast(String type, String title, String body,
                                         String actionUrl, boolean emailDelivery) {
        return broadcast(type, title, body, actionUrl, emailDelivery, false);
    }

    @Transactional
    public Map<String, Object> broadcast(String type, String title, String body,
                                         String actionUrl, boolean emailDelivery, boolean smsDelivery) {
        int created = 0;
        int emailAttempted = 0;
        int smsAttempted = 0;
        for (User user : users.findAllByStatus("active")) {
            UserNotification saved = persist(user.getUserId(), type, title, body, actionUrl,
                    "broadcast:" + UUID.randomUUID());
            created++;
            if (emailDelivery && user.isEmailNotificationsEnabled() && user.getEmail() != null
                    && !user.getEmail().isBlank()) emailAttempted++;
            if (smsDelivery && user.isSmsNotificationsEnabled() && user.getPhone() != null
                    && !user.getPhone().isBlank()) smsAttempted++;
            deliverOptionalChannels(user, saved.getTitle(), saved.getBody(), emailDelivery, smsDelivery, null);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("in_app_created", created);
        result.put("email_attempted", emailAttempted);
        result.put("sms_attempted", smsAttempted);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> searchRecipients(String query) {
        var page = users.searchAdminUsers(
                query == null || query.isBlank() ? null : query.trim(),
                "active",
                PageRequest.of(0, 25)
        );
        List<Map<String, Object>> items = page.getContent().stream().map(user -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", user.getUserId());
            row.put("external_id", user.getExternalId());
            row.put("username", user.getUsername());
            row.put("display_name", user.getDisplayName());
            row.put("email", user.getEmail());
            row.put("phone", user.getPhone());
            row.put("email_enabled", user.isEmailNotificationsEnabled());
            row.put("sms_enabled", user.isSmsNotificationsEnabled());
            return row;
        }).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", page.getTotalElements());
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> templateFields() {
        List<Map<String, String>> fields = List.of(
                templateField("username", "نام کاربری", "پوریا"),
                templateField("display_name", "نام نمایشی", "پوریا رضوی"),
                templateField("name", "نام نمایشی (نام مستعار)", "پوریا رضوی"),
                templateField("email", "ایمیل", "user@example.com"),
                templateField("phone", "شماره موبایل", "09120000000"),
                templateField("user_id", "شناسه عددی کاربر", "1024"),
                templateField("external_id", "شناسه عمومی حساب", "usr_xxxxxxxx"),
                templateField("bio", "درباره من", "گیمر و عضو Rayler"),
                templateField("location", "موقعیت مکانی", "تهران"),
                templateField("website_url", "وب‌سایت", "https://example.com"),
                templateField("status", "وضعیت حساب", "active"),
                templateField("role", "بالاترین نقش حساب", "user / admin / superuser / owner"),
                templateField("is_admin", "آیا مدیر است؟", "true / false"),
                templateField("is_superuser", "آیا ابرمدیر است؟", "true / false"),
                templateField("is_owner", "آیا مالک است؟", "true / false"),
                templateField("registered_at", "تاریخ عضویت", "2026-01-01")
        );
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("syntax", "##field_name");
        result.put("fields", fields);
        return result;
    }

    @Transactional
    public Map<String, Object> adminSend(Long adminId, Map<String, Object> body) {
        if (body == null) throw new IllegalArgumentException("notification_body_required");
        String titleTemplate = clean(body.get("title"), 180, "");
        String messageTemplate = clean(body.get("body"), 4000, "");
        String type = clean(body.get("type"), 48, "announcement");
        String actionUrlTemplate = nullableText(body.get("action_url"));
        String subjectTemplate = clean(body.get("email_subject"), 180, titleTemplate);
        String htmlTemplate = nullableText(body.get("email_html"));
        boolean sendInApp = Boolean.parseBoolean(String.valueOf(body.getOrDefault("send_in_app", true)));
        boolean sendEmail = Boolean.parseBoolean(String.valueOf(body.getOrDefault("send_email", false)));
        boolean sendSms = Boolean.parseBoolean(String.valueOf(body.getOrDefault("send_sms", false)));
        // SMS has no separate title field. When enabled, the title is glued to
        // the message body with two blank lines (like a headline over the text).
        boolean smsAppendTitle = Boolean.parseBoolean(String.valueOf(body.getOrDefault("sms_append_title", true)));
        if (!sendInApp && !sendEmail && !sendSms) {
            throw new IllegalArgumentException("notification_channel_required");
        }
        if (messageTemplate.isBlank()) throw new IllegalArgumentException("notification_body_required");
        if (sendInApp && titleTemplate.isBlank()) throw new IllegalArgumentException("notification_title_required_for_in_app");
        if (sendEmail && subjectTemplate.isBlank()) throw new IllegalArgumentException("notification_email_subject_required");
        if (htmlTemplate != null && htmlTemplate.length() > 100_000) {
            throw new IllegalArgumentException("notification_email_html_too_long");
        }

        List<User> targets;
        Object rawIds = body.get("user_ids");
        if (rawIds instanceof List<?> values) {
            if (values.isEmpty()) throw new IllegalArgumentException("notification_recipients_required");
            List<Long> ids = values.stream().map(v -> Long.valueOf(String.valueOf(v))).distinct().toList();
            if (ids.size() > 500) throw new IllegalArgumentException("notification_recipient_limit_exceeded");
            targets = users.findAllById(ids);
            if (targets.size() != ids.size()) throw new IllegalArgumentException("notification_recipient_not_found");
            if (targets.stream().anyMatch(user -> !"active".equalsIgnoreCase(user.getStatus()))) {
                throw new IllegalArgumentException("notification_recipient_not_active");
            }
        } else if (body.get("user_id") != null) {
            User target = resolveUser(String.valueOf(body.get("user_id")));
            if (target == null || !"active".equalsIgnoreCase(target.getStatus())) {
                throw new IllegalArgumentException("notification_recipient_not_found");
            }
            targets = List.of(target);
        } else if (Boolean.parseBoolean(String.valueOf(body.getOrDefault("broadcast", false)))) {
            targets = users.findAllByStatus("active");
        } else {
            throw new IllegalArgumentException("notification_recipients_required");
        }

        int processed = 0;
        int inAppSent = 0;
        for (User target : targets) {
            String renderedTitle = renderTemplate(titleTemplate, target);
            String renderedMessage = renderTemplate(messageTemplate, target);
            String renderedUrl = actionUrlTemplate == null ? null : renderTemplate(actionUrlTemplate, target);
            String renderedSubject = renderTemplate(subjectTemplate, target);
            String renderedHtml = htmlTemplate == null ? null : renderTemplate(htmlTemplate, target);

            if (sendInApp) {
                persist(target.getUserId(), type, renderedTitle, renderedMessage, renderedUrl,
                        "admin:" + adminId + ":" + UUID.randomUUID());
                inAppSent++;
            }
            String smsBody = sendSms && smsAppendTitle && !renderedTitle.isBlank()
                    ? renderedTitle + "\n\n" + renderedMessage
                    : renderedMessage;
            deliverOptionalChannels(target, renderedSubject, smsBody, sendEmail, sendSms, renderedHtml);
            processed++;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("sent", processed);
        result.put("target_count", targets.size());
        result.put("in_app_sent", inAppSent);
        result.put("email_requested", sendEmail);
        result.put("sms_requested", sendSms);
        return result;
    }

    private static Map<String, String> templateField(String key, String label, String example) {
        Map<String, String> field = new LinkedHashMap<>();
        field.put("key", key);
        field.put("token", "##" + key);
        field.put("label", label);
        field.put("example", example);
        return field;
    }

    private static String renderTemplate(String template, User user) {
        if (template == null || template.isEmpty() || user == null) return template;
        Map<String, String> values = new LinkedHashMap<>();
        values.put("username", safe(user.getUsername()));
        values.put("display_name", safe(user.getDisplayName(), safe(user.getUsername())));
        values.put("name", safe(user.getDisplayName(), safe(user.getUsername())));
        values.put("email", safe(user.getEmail()));
        values.put("phone", safe(user.getPhone()));
        values.put("user_id", user.getUserId() == null ? "" : String.valueOf(user.getUserId()));
        values.put("external_id", safe(user.getExternalId()));
        values.put("bio", safe(user.getBio()));
        values.put("location", safe(user.getLocation()));
        values.put("website_url", safe(user.getWebsiteUrl()));
        values.put("status", safe(user.getStatus()));
        String role = user.isOwner() ? "owner" : user.isSuperAdmin() ? "superuser" : user.isAdmin() ? "admin" : "user";
        values.put("role", role);
        values.put("is_admin", String.valueOf(user.isAdmin()));
        values.put("is_superuser", String.valueOf(user.isSuperAdmin()));
        values.put("is_owner", String.valueOf(user.isOwner()));
        values.put("registered_at", user.getCreatedAt() == null ? "" : user.getCreatedAt().toString());
        Matcher matcher = Pattern.compile("##([A-Za-z][A-Za-z0-9_]*)").matcher(template);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            String replacement = values.get(matcher.group(1).toLowerCase(java.util.Locale.ROOT));
            if (replacement == null) replacement = matcher.group();
            matcher.appendReplacement(output, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(output);
        return output.toString();
    }

    private static String safe(String value) { return value == null ? "" : value; }
    private static String safe(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    @Transactional
    public UserNotification create(Long userId, String category, String title, String body, String eventKey) {
        return create(userId, category, title, body, null, eventKey);
    }

    /** Same as {@link #create(Long, String, String, String, String)} but also records a
     *  safe in-app action URL so the client can open the related page on click. */
    @Transactional
    public UserNotification create(Long userId, String category, String title, String body,
                                   String actionUrl, String eventKey) {
        if (userId == null) return null;
        if (eventKey != null && notifications.existsByDedupeKey(eventKey)) return null;
        User user = users.findById(userId).orElse(null);
        if (user == null) return null;
        UserNotification saved = persist(userId, category, title, body, actionUrl, eventKey);
        deliverOptionalChannels(user, saved.getTitle(), saved.getBody(), true, true, null);
        return saved;
    }

    /** Deliver email/SMS channels only (no in-app row); respects user preferences. */
    public void deliverExternalOnly(Long userId, String subject, String body, boolean emailDelivery, boolean smsDelivery) {
        if (userId == null) return;
        User user = users.findById(userId).orElse(null);
        if (user == null) return;
        deliverOptionalChannels(user, subject, body, emailDelivery, smsDelivery, null);
    }

    private UserNotification persist(Long userId, String type, String title, String body,
                                     String actionUrl, String dedupeKey) {
        if (userId == null) throw new IllegalArgumentException("notification_user_required");
        String safeType = clean(type, 48, "system").toLowerCase();
        if (!safeType.matches("[a-z0-9_-]{1,48}")) {
            throw new IllegalArgumentException("notification_type_invalid");
        }
        String safeTitle = clean(title, 180, "");
        String safeBody = clean(body, 4000, "");
        if (safeTitle.isBlank() || safeBody.isBlank()) {
            throw new IllegalArgumentException("notification_content_invalid");
        }
        String safeUrl = nullableText(actionUrl);
        if (safeUrl != null && (safeUrl.length() > 512
                || (!(safeUrl.startsWith("/") && !safeUrl.startsWith("//")) && !safeUrl.startsWith("https://")))) {
            throw new IllegalArgumentException("notification_url_invalid");
        }
        if (dedupeKey != null && dedupeKey.length() > 160) {
            throw new IllegalArgumentException("notification_dedupe_key_invalid");
        }
        UserNotification saved = notifications.save(UserNotification.builder()
                .userId(userId)
                .eventType(safeType)
                .title(safeTitle)
                .body(safeBody)
                .actionUrl(safeUrl)
                .dedupeKey(dedupeKey)
                .build());
        streams.publish(userId, map(saved));
        return saved;
    }

    private void deliverOptionalChannels(User user, String subject, String body,
                                         boolean emailDelivery, boolean smsDelivery, String html) {
        if (emailDelivery && smtpEnabled && user.isEmailNotificationsEnabled()
                && user.getEmail() != null && !user.getEmail().isBlank()) {
            try {
                if (html == null || html.isBlank()) emailSender.send(user.getEmail(), subject, body);
                else emailSender.sendHtml(user.getEmail(), subject, html, body);
            } catch (RuntimeException ignored) {
                // In-app notification is already persisted; external delivery failure must not undo it.
            }
        }
        if (smsDelivery && user.isSmsNotificationsEnabled()
                && user.getPhone() != null && !user.getPhone().isBlank()) {
            try {
                smsSender.sendText(user.getPhone(), body);
            } catch (RuntimeException ignored) {
                // In-app notification is already persisted; external delivery failure must not undo it.
            }
        }
    }

    private User resolveUser(String identifier) {
        User user = null;
        try {
            user = users.findById(Long.valueOf(identifier)).orElse(null);
        } catch (NumberFormatException ignored) {
            // Continue with public identifiers.
        }
        if (user == null) user = users.findByExternalId(identifier).orElse(null);
        if (user == null) user = users.findByPhone(identifier).orElse(null);
        if (user == null) user = users.findByEmailIgnoreCase(identifier).orElse(null);
        return user;
    }

    private Map<String, Object> map(UserNotification notification) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", notification.getExternalId());
        row.put("event_type", notification.getEventType());
        row.put("category", notification.getEventType());
        row.put("title", notification.getTitle());
        row.put("body", notification.getBody());
        row.put("action_url", notification.getActionUrl());
        row.put("read", notification.getReadAt() != null);
        row.put("read_at", notification.getReadAt() == null ? null : notification.getReadAt().toString());
        row.put("created_at", notification.getCreatedAt() == null ? null : notification.getCreatedAt().toString());
        return row;
    }

    private static String clean(Object value, int maxLength, String fallback) {
        String result = value == null ? "" : String.valueOf(value).trim();
        if (result.isBlank()) result = fallback;
        return result.length() <= maxLength ? result : result.substring(0, maxLength);
    }

    private static String nullableText(Object value) {
        if (value == null) return null;
        String result = String.valueOf(value).trim();
        return result.isEmpty() ? null : result;
    }
}
