package com.rayler.support;

import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Pushes ticket changes to both the owner and authorized staff in real time. */
@Service
public class SupportTicketStreamService {
    private static final long TIMEOUT_MS = 30L * 60 * 1000;
    private final Map<String, Set<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter open(String ticketExternalId) {
        String key = normalize(ticketExternalId);
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        emitters.computeIfAbsent(key, ignored -> ConcurrentHashMap.newKeySet()).add(emitter);
        Runnable cleanup = () -> {
            Set<SseEmitter> group = emitters.get(key);
            if (group != null) {
                group.remove(emitter);
                if (group.isEmpty()) emitters.remove(key, group);
            }
        };
        emitter.onCompletion(cleanup);
        emitter.onTimeout(() -> { cleanup.run(); emitter.complete(); });
        emitter.onError(error -> cleanup.run());
        try { emitter.send(SseEmitter.event().name("ready").data(Map.of("ok", true))); }
        catch (IOException | IllegalStateException ex) { cleanup.run(); }
        return emitter;
    }

    public void publish(String ticketExternalId, String eventName, Object payload) {
        Set<SseEmitter> group = emitters.get(normalize(ticketExternalId));
        if (group == null || group.isEmpty()) return;
        for (SseEmitter emitter : group) {
            try { emitter.send(SseEmitter.event().name(eventName).data(payload)); }
            catch (Exception ex) {
                group.remove(emitter);
                try { emitter.complete(); } catch (Exception ignored) { }
            }
        }
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("ticket_id_required");
        return value.trim();
    }
}
