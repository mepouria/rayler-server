package com.rayler.web.launcher;

import com.rayler.domain.launcher.LauncherLiveSession;
import com.rayler.domain.launcher.LauncherLiveSessionRepository;
import com.rayler.security.CurrentUser;
import jakarta.transaction.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Authenticated launcher-process heartbeat. This is deliberately distinct from product process presence. */
@RestController
@RequestMapping("/v1/launcher")
public class LauncherPresenceController {
    private final LauncherLiveSessionRepository sessions;
    private final CurrentUser currentUser;

    public LauncherPresenceController(LauncherLiveSessionRepository sessions, CurrentUser currentUser) {
        this.sessions = sessions;
        this.currentUser = currentUser;
    }

    @PostMapping("/presence")
    @Transactional
    public Map<String, Object> presence(@RequestBody Map<String, Object> body) {
        Long userId = currentUser.requireUserId();
        String instanceId = text(body.get("instance_id"));
        String version = text(body.get("launcher_version"));
        boolean online = !Boolean.FALSE.equals(body.get("online"));
        if (instanceId == null || !instanceId.matches("[A-Za-z0-9_-]{16,64}")) {
            throw new IllegalArgumentException("launcher_presence_instance_invalid");
        }
        if (version == null || !version.matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,31}")) {
            throw new IllegalArgumentException("launcher_presence_version_invalid");
        }
        if (!online) {
            sessions.deleteByInstanceIdAndUserId(instanceId, userId);
            return Map.of("ok", true, "online", false);
        }
        LauncherLiveSession session = sessions.findByInstanceId(instanceId).orElseGet(LauncherLiveSession::new);
        if (session.getUserId() != null && !session.getUserId().equals(userId)) {
            // Never let another account take over a process identifier.
            throw new IllegalArgumentException("launcher_presence_instance_conflict");
        }
        session.setInstanceId(instanceId);
        session.setUserId(userId);
        session.setLauncherVersion(version);
        session.setLastSeenAt(Instant.now());
        sessions.save(session);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("online", true);
        result.put("launcher_version", version);
        result.put("window_seconds", 45);
        return result;
    }

    private static String text(Object value) {
        if (value == null) return null;
        String text = String.valueOf(value).trim();
        return text.isBlank() ? null : text;
    }
}
