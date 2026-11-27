package com.rayler.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Realtime push layer for the live support chat.
 *
 * Instead of clients hammering the polling endpoint every couple of seconds,
 * every chat participant holds one Server-Sent-Events stream. Whenever a
 * message is stored (or a session changes state) the event is pushed to all
 * connected emitters of that session instantly. The polling endpoint remains
 * available as a fallback for proxies that buffer SSE.
 */
@Service
public class LiveChatStreamService {

    private static final Logger log = LoggerFactory.getLogger(LiveChatStreamService.class);
    private static final long TIMEOUT_MS = 30L * 60 * 1000;

    public enum Channel { USER, ADMIN }

    private record Key(Long sessionId, Channel channel, Long watcherId) { }

    private final Map<Key, SseEmitter> emitters = new ConcurrentHashMap<>();
    private final AtomicLong emitterIds = new AtomicLong();

    /** Opens a stream; heartbeat + completion are handled by the emitter callbacks. */
    public SseEmitter open(Long sessionId, Channel channel, Long watcherId, Long fallbackSessionId) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        Long effectiveSession = sessionId != null ? sessionId : fallbackSessionId;
        Key key = new Key(effectiveSession, channel, watcherId);
        // A watcher has at most one live stream per channel: replace the old one.
        emitters.keySet().stream().filter(k -> k.channel() == channel && k.watcherId().equals(watcherId))
                .toList().forEach(old -> {
                    SseEmitter stale = emitters.remove(old);
                    if (stale != null) stale.complete();
                });
        emitters.put(key, emitter);
        Runnable cleanup = () -> emitters.remove(key);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(() -> { cleanup.run(); emitter.complete(); });
        emitter.onError(t -> cleanup.run());
        try {
            emitter.send(SseEmitter.event().name("ready").data(Map.of("ok", true)));
        } catch (IOException | IllegalStateException ex) {
            cleanup.run();
        }
        return emitter;
    }

    /** Pushes a chat event to every watcher of the session. Never throws. */
    public void publish(Long sessionId, String event, Object payload) {
        if (sessionId == null) return;
        emitters.forEach((key, emitter) -> {
            if (!sessionId.equals(key.sessionId())) return;
            try {
                emitter.send(SseEmitter.event().name(event).data(payload));
            } catch (Exception ex) {
                emitters.remove(key);
                try { emitter.complete(); } catch (Exception ignored) { }
            }
        });
    }

    /** Notifies admin dashboards (channel ADMIN) about any session list change. */
    public void publishAdminRefresh(Long sessionId, Object payload) {
        emitters.forEach((key, emitter) -> {
            if (key.channel() != Channel.ADMIN) return;
            try {
                emitter.send(SseEmitter.event().name("sessions").data(payload));
            } catch (Exception ex) {
                emitters.remove(key);
                try { emitter.complete(); } catch (Exception ignored) { }
            }
        });
        if (sessionId != null) publish(sessionId, "sessions", payload);
    }

    public int connectedStreams() {
        return emitters.size();
    }

    /** Admins with at least one live authenticated support-console stream. */
    public Set<Long> connectedAdminIds() {
        return emitters.keySet().stream()
                .filter(key -> key.channel() == Channel.ADMIN && key.watcherId() != null)
                .map(Key::watcherId).collect(Collectors.toUnmodifiableSet());
    }
}
