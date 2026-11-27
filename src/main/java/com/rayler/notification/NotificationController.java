package com.rayler.notification;

import com.rayler.security.CurrentUser;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

@RestController
public class NotificationController {

    private final NotificationService service;
    private final NotificationStreamService streams;
    private final CurrentUser current;

    public NotificationController(
            NotificationService service,
            NotificationStreamService streams,
            CurrentUser current
    ) {
        this.service = service;
        this.streams = streams;
        this.current = current;
    }

    @GetMapping("/v1/notifications")
    public Map<String, Object> list(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) Boolean unread
    ) {
        return service.list(current.requireUserId(), limit, offset, unread);
    }

    @GetMapping(
            value = "/v1/notifications/stream",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE
    )
    public SseEmitter stream() {
        return streams.open(current.requireUserId());
    }

    @PostMapping("/v1/notifications/{notificationId}/read")
    public Map<String, Object> read(
            @PathVariable String notificationId
    ) {
        return service.markRead(
                current.requireUserId(),
                notificationId
        );
    }

    @PostMapping("/v1/notifications/read-all")
    public Map<String, Object> readAll() {
        return service.markAllRead(current.requireUserId());
    }

    @GetMapping("/v1/notifications/preferences")
    public Map<String, Object> preferences() {
        return service.preferences(
                current.requireUserId(),
                null,
                null
        );
    }

    @PatchMapping("/v1/notifications/preferences")
    public Map<String, Object> updatePreferences(
            @RequestBody Map<String, Object> body
    ) {
        Boolean email = body != null && body.containsKey("email_enabled")
                ? Boolean.valueOf(String.valueOf(body.get("email_enabled")))
                : null;

        Boolean sms = body != null && body.containsKey("sms_enabled")
                ? Boolean.valueOf(String.valueOf(body.get("sms_enabled")))
                : null;

        return service.preferences(
                current.requireUserId(),
                email,
                sms
        );
    }
}