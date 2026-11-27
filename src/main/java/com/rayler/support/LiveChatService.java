package com.rayler.support;

import com.rayler.domain.support.*;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.ConflictException;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.NotFoundException;
import com.rayler.media.MediaStorageService;
import com.rayler.settings.SettingsService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/**
 * Online (live) support chat. Realtime is achieved with lightweight polling:
 * the client calls GET .../messages?afterId=N every couple of seconds and only
 * new messages come back. Reliable behind any proxy, no websocket infra needed.
 */
@Service
public class LiveChatService {

    private final SupportChatSessionRepository sessions;
    private final SupportChatMessageRepository messages;
    private final UserRepository users;
    private final MediaStorageService media;
    private final SettingsService settings;
    private final SupportUserProfileStatsRepository stats;
    private final SupportTicketRepository tickets;
    private final LiveChatStreamService stream;

    public LiveChatService(SupportChatSessionRepository sessions, SupportChatMessageRepository messages,
                           UserRepository users, MediaStorageService media, SettingsService settings,
                           SupportUserProfileStatsRepository stats, SupportTicketRepository tickets,
                           LiveChatStreamService stream) {
        this.sessions = sessions;
        this.messages = messages;
        this.users = users;
        this.media = media;
        this.settings = settings;
        this.stats = stats;
        this.tickets = tickets;
        this.stream = stream;
    }

    @Transactional
    SupportChatSession ensureOpenSession(Long userId) {
        if (!settings.isOn(SettingsService.SUPPORT_LIVE_CHAT_ENABLED)) throw new ConflictException("chat_disabled");
        return sessions.findFirstByAccountIdAndStatusOrderByCreatedAtDesc(userId, "open")
                .orElseGet(() -> sessions.save(SupportChatSession.builder()
                        .accountId(userId).status("open").lastMessageAt(Instant.now()).build()));
    }

    @Transactional
    public Map<String, Object> openSession(Long userId) {
        return sessionMap(ensureOpenSession(userId), 0L);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> mySession(Long userId) {
        SupportChatSession session = sessions.findFirstByAccountIdOrderByCreatedAtDesc(userId).orElse(null);
        if (session == null) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("session", null);
            empty.put("messages", List.of());
            empty.put("lastId", 0L);
            return empty;
        }
        return sessionMap(session, 0L);
    }

    @Transactional
    public Map<String, Object> sendUserMessage(Long userId, String body, MultipartFile attachment) {
        // Transparent recovery: if the previous session was closed/missing, start a fresh one instead of failing.
        SupportChatSession session = sessions.findFirstByAccountIdAndStatusOrderByCreatedAtDesc(userId, "open")
                .orElseGet(() -> ensureOpenSession(userId));
        if (!"open".equals(session.getStatus())) session = ensureOpenSession(userId);
        SupportChatMessage saved = saveMessage(session, userId, "user", body, attachment);
        Map<String, Object> snapshot = sessionMap(session, 0L);
        // Realtime push: every admin dashboard watching this session gets the message instantly.
        stream.publish(session.getId(), "message", messageEvent(saved));
        stream.publishAdminRefresh(session.getId(), Map.of("sessionId", session.getId(), "reason", "message"));
        return snapshot;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> pollUser(Long userId, long afterId) {
        SupportChatSession session = sessions.findFirstByAccountIdOrderByCreatedAtDesc(userId).orElse(null);
        if (session == null) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("session", null);
            empty.put("messages", List.of());
            empty.put("lastId", afterId);
            return empty;
        }
        return sessionMap(session, afterId);
    }

    @Transactional
    public Map<String, Object> closeByUser(Long userId) {
        // Idempotent: closing an already-closed/missing session still succeeds so the client can reset cleanly.
        sessions.findFirstByAccountIdAndStatusOrderByCreatedAtDesc(userId, "open").ifPresent(session -> {
            session.setStatus("closed");
            sessions.save(session);
            stream.publishAdminRefresh(session.getId(), Map.of("sessionId", session.getId(), "reason", "closed"));
        });
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("status", "closed");
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> adminSessions(String status, String q) {
        List<SupportChatSession> rows = status != null && !status.isBlank()
                ? sessions.findByStatusOrderByPinnedDescLastMessageAtDesc(status)
                : sessions.findAllByOrderByPinnedDescLastMessageAtDesc();
        List<Map<String, Object>> items = new ArrayList<>();
        for (SupportChatSession session : rows) {
            User account = users.findById(session.getAccountId()).orElse(null);
            if (q != null && !q.isBlank() && account != null) {
                String needle = q.toLowerCase(Locale.ROOT);
                String username = account.getUsername() == null ? "" : account.getUsername().toLowerCase(Locale.ROOT);
                String displayName = account.getDisplayName() == null ? "" : account.getDisplayName().toLowerCase(Locale.ROOT);
                if (!username.contains(needle) && !displayName.contains(needle)) continue;
            }
            Map<String, Object> item = sessionSummary(session, account);
            item.put("messageCount", messages.countBySessionId(session.getId()));
            items.add(item);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", items.size());
        result.put("openCount", sessions.countByStatus("open"));
        return result;
    }

    @Transactional
    public Map<String, Object> sendAdminMessage(Long sessionId, Long adminId, String body, MultipartFile attachment) {
        SupportChatSession session = sessions.findById(sessionId)
                .orElseThrow(() -> new NotFoundException("chat_not_found"));
        session.setAssignedAdminId(adminId);
        if ("open".equals(session.getStatus())) sessions.save(session);
        SupportChatMessage saved = saveMessage(session, adminId, "admin", body, attachment);
        Map<String, Object> snapshot = sessionMap(session, 0L);
        // Realtime push to the user (and to any other admin watching this session).
        stream.publish(session.getId(), "message", messageEvent(saved));
        stream.publishAdminRefresh(session.getId(), Map.of("sessionId", session.getId(), "reason", "message"));
        return snapshot;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> pollAdmin(Long sessionId, long afterId) {
        SupportChatSession session = sessions.findById(sessionId)
                .orElseThrow(() -> new NotFoundException("chat_not_found"));
        return sessionMap(session, afterId);
    }

    @Transactional
    public Map<String, Object> adminSetStatus(Long sessionId, String status) {
        if (!"open".equals(status) && !"closed".equals(status)) throw new IllegalArgumentException("invalid_status");
        SupportChatSession session = sessions.findById(sessionId)
                .orElseThrow(() -> new NotFoundException("chat_not_found"));
        session.setStatus(status);
        sessions.save(session);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("status", status);
        stream.publish(sessionId, "session", Map.of("sessionId", sessionId, "status", status));
        stream.publishAdminRefresh(sessionId, Map.of("sessionId", sessionId, "reason", status));
        return result;
    }

    @Transactional
    public Map<String, Object> adminSetPinned(Long sessionId, boolean pinned) {
        SupportChatSession session = sessions.findById(sessionId)
                .orElseThrow(() -> new NotFoundException("chat_not_found"));
        session.setPinned(pinned);
        sessions.save(session);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("pinned", pinned);
        return result;
    }

    /** Admin-only profile summary of the user behind a chat session. */
    @Transactional(readOnly = true)
    public Map<String, Object> adminSessionProfile(Long sessionId) {
        SupportChatSession session = sessions.findById(sessionId)
                .orElseThrow(() -> new NotFoundException("chat_not_found"));
        return userProfile(session.getAccountId());
    }

    /** Admin-only profile summary of a user (orders/licenses/tickets counts included). */
    @Transactional(readOnly = true)
    public Map<String, Object> userProfile(Long userId) {
        User user = users.findById(userId).orElseThrow(() -> new NotFoundException("user_not_found"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userId", user.getUserId());
        m.put("username", user.getUsername() == null ? "" : user.getUsername());
        m.put("displayName", user.getDisplayName() == null ? "" : user.getDisplayName());
        m.put("email", user.getEmail() == null ? "" : user.getEmail());
        m.put("phone", user.getPhone() == null ? "" : user.getPhone());
        m.put("status", user.getStatus() == null ? "" : user.getStatus());
        m.put("avatarUrl", user.getAvatarUrl() == null ? "" : user.getAvatarUrl());
        m.put("registeredAt", user.getCreatedAt() == null ? null : user.getCreatedAt().toString());
        m.put("ordersCount", stats.countOrdersByAccountId(userId));
        m.put("licensesCount", stats.countLicensesByUserId(userId));
        m.put("ticketsCount", tickets.countByOwnerUserId(userId));
        return m;
    }

    /** Admin-only attachment download; the message must belong to a known session (all sessions are admin-visible). */
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> adminAttachment(Long messageId) {
        SupportChatMessage m = messages.findById(messageId)
                .orElseThrow(() -> new NotFoundException("chat_message_not_found"));
        String url = m.getAttachmentUrl();
        if (url == null || url.isBlank()) throw new NotFoundException("attachment_not_found");
        String name = url.substring(url.lastIndexOf('/') + 1);
        Path file = media.root().resolve(name).normalize();
        if (!file.getParent().equals(media.root())) throw new NotFoundException("attachment_not_found");
        byte[] bytes;
        try { bytes = Files.readAllBytes(file); }
        catch (Exception e) { throw new NotFoundException("attachment_not_found"); }
        String mime = m.getAttachmentType() == null || m.getAttachmentType().isBlank() ? "application/octet-stream" : m.getAttachmentType();
        MediaType parsed;
        try { parsed = MediaType.parseMediaType(mime); }
        catch (Exception e) { parsed = MediaType.APPLICATION_OCTET_STREAM; }
        String fileName = m.getAttachmentName() == null || m.getAttachmentName().isBlank() ? name : m.getAttachmentName().replace("\"", "");
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=\"" + fileName + "\"")
                .contentType(parsed)
                .body(bytes);
    }

    private SupportChatMessage saveMessage(SupportChatSession session, Long senderId, String senderType, String body, MultipartFile attachment) {
        boolean hasAttachment = attachment != null && !attachment.isEmpty();
        String content = body == null ? "" : body.trim();
        if (content.isEmpty() && !hasAttachment) throw new IllegalArgumentException("chat_message_empty");
        if (content.length() > 2000) throw new IllegalArgumentException("chat_message_empty");
        SupportChatMessage.SupportChatMessageBuilder builder = SupportChatMessage.builder()
                .sessionId(session.getId()).senderUserId(senderId).senderType(senderType)
                .body(content.isEmpty() ? " " : content);
        if (hasAttachment) {
            String path = media.storeAttachment(attachment, "chat", senderId);
            builder.attachmentUrl(path)
                    .attachmentName(attachment.getOriginalFilename() == null ? "attachment" : attachment.getOriginalFilename())
                    .attachmentType(attachment.getContentType() == null ? "" : attachment.getContentType())
                    .attachmentSize(attachment.getSize());
        }
        SupportChatMessage saved = messages.save(builder.build());
        session.setLastMessageAt(Instant.now());
        sessions.save(session);
        return saved;
    }

    /** Small realtime payload pushed over SSE for a freshly stored message. */
    private Map<String, Object> messageEvent(SupportChatMessage m) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", m.getId());
        v.put("sessionId", m.getSessionId());
        v.put("body", m.getBody());
        v.put("senderType", m.getSenderType());
        v.put("senderUserId", m.getSenderUserId());
        v.put("attachmentUrl", m.getAttachmentUrl());
        v.put("attachmentName", m.getAttachmentName());
        v.put("attachmentType", m.getAttachmentType());
        v.put("attachmentSize", m.getAttachmentSize());
        v.put("createdAt", m.getCreatedAt() == null ? null : m.getCreatedAt().toString());
        return v;
    }

    private Map<String, Object> sessionMap(SupportChatSession session, long afterId) {
        List<SupportChatMessage> rows = afterId > 0
                ? messages.findBySessionIdAndIdGreaterThanOrderByIdAsc(session.getId(), afterId)
                : messages.findTop200BySessionIdOrderByIdAsc(session.getId());
        long lastId = rows.isEmpty() ? afterId : rows.get(rows.size() - 1).getId();
        User account = users.findById(session.getAccountId()).orElse(null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("session", sessionSummary(session, account));
        result.put("messages", rows.stream().map(this::messageMap).toList());
        result.put("lastId", lastId);
        return result;
    }

    private Map<String, Object> sessionSummary(SupportChatSession session, User account) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", session.getId());
        item.put("external_id", session.getExternalId());
        item.put("status", session.getStatus());
        item.put("pinned", session.isPinned());
        item.put("createdAt", session.getCreatedAt() == null ? null : session.getCreatedAt().toString());
        item.put("lastMessageAt", session.getLastMessageAt() == null ? null : session.getLastMessageAt().toString());
        item.put("assigned_admin_id", session.getAssignedAdminId());
        item.put("account", account == null ? null : Map.of(
                "username", account.getUsername() == null ? "" : account.getUsername(),
                "displayName", account.getDisplayName() == null ? "" : account.getDisplayName(),
                "avatarUrl", account.getAvatarUrl() == null ? "" : account.getAvatarUrl()));
        return item;
    }

    private Map<String, Object> messageMap(SupportChatMessage m) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", m.getId());
        v.put("body", m.getBody());
        v.put("senderType", m.getSenderType());
        v.put("senderUserId", m.getSenderUserId());
        User sender = users.findById(m.getSenderUserId()).orElse(null);
        v.put("sender", sender == null ? null : Map.of(
                "username", sender.getUsername() == null ? "" : sender.getUsername(),
                "displayName", sender.getDisplayName() == null ? "" : sender.getDisplayName(),
                "avatarUrl", sender.getAvatarUrl() == null ? "" : sender.getAvatarUrl()));
        v.put("attachmentUrl", m.getAttachmentUrl());
        v.put("attachmentName", m.getAttachmentName());
        v.put("attachmentType", m.getAttachmentType());
        v.put("attachmentSize", m.getAttachmentSize());
        v.put("createdAt", m.getCreatedAt() == null ? null : m.getCreatedAt().toString());
        return v;
    }
}
