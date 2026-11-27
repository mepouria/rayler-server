package com.rayler.notification;

import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

@Service
public class NotificationStreamService {
    private final Map<Long, Set<SseEmitter>> streams = new ConcurrentHashMap<>();

    public SseEmitter open(Long userId) {
        SseEmitter emitter = new SseEmitter(0L);
        Set<SseEmitter> set = streams.computeIfAbsent(userId, ignored -> new CopyOnWriteArraySet<>());
        set.add(emitter);
        Runnable remove = () -> {
            set.remove(emitter);
            if (set.isEmpty()) streams.remove(userId, set);
        };
        emitter.onCompletion(remove);
        emitter.onTimeout(() -> { remove.run(); emitter.complete(); });
        emitter.onError(error -> remove.run());
        try { emitter.send(SseEmitter.event().name("ready").data(Map.of("connected", true))); }
        catch (IOException e) { remove.run(); emitter.completeWithError(e); }
        return emitter;
    }

    public void publish(Long userId, Map<String, Object> notification) {
        send(userId, "notification", notification);
    }

    /** Publish a custom named event (e.g. tiny XP toasts) on the user's stream. */
    public void publishEvent(Long userId, String eventName, Map<String, Object> payload) {
        send(userId, eventName, payload);
    }

    private void send(Long userId, String eventName, Map<String, Object> payload) {
        Set<SseEmitter> set = streams.get(userId);
        if (set == null) return;
        for (SseEmitter emitter : set) {
            try { emitter.send(SseEmitter.event().name(eventName).data(payload)); }
            catch (IOException e) { set.remove(emitter); emitter.completeWithError(e); }
        }
    }
}
