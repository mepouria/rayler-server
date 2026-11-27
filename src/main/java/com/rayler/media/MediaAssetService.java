package com.rayler.media;

import com.rayler.domain.media.MediaAsset;
import com.rayler.domain.media.MediaAssetRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.NotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

/**
 * Media & Storage: the admin-controlled file library. Every asset is either a
 * "media" file (rendered with the video player / image viewer when embedded)
 * or a "download" file (forced download). Access is public or restricted to
 * logged-in users. Publisher uploads wait for admin approval.
 */
@Service
public class MediaAssetService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";

    private final MediaAssetRepository assets;
    private final UserRepository users;

    @Value("${rayler.storage.assets-dir:./storage/assets}")
    private String assetsDir;
    @Value("${rayler.storage.max-asset-size-mb:2048}")
    private long maxAssetSizeMb;

    public MediaAssetService(MediaAssetRepository assets, UserRepository users) {
        this.assets = assets; this.users = users;
    }

    public Path resolveStoragePath(String storageKey) {
        if (storageKey == null || !storageKey.matches("[a-zA-Z0-9._-]{6,128}")) {
            throw new IllegalArgumentException("media_key_invalid");
        }
        return Path.of(assetsDir).resolve(storageKey).normalize();
    }

    // ------------------------------------------------------------------
    // Admin surface
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Map<String, Object> adminList(String q, String kind, int page, int size) {
        String query = q == null || q.isBlank() ? null : q.trim();
        String kindFilter = kind == null || kind.isBlank() ? null : kind.trim();
        Page<MediaAsset> data = assets.search(query, kindFilter,
                PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 60))));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", data.getContent().stream().map(a -> map(a, true)).toList());
        result.put("total", data.getTotalElements());
        result.put("page", data.getNumber());
        result.put("size", data.getSize());
        return result;
    }

    @Transactional
    public Map<String, Object> adminUpload(MultipartFile file, Map<String, Object> meta, Long adminId) {
        User admin = users.findById(adminId).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        MediaAsset asset = store(file, meta, admin.getUserId(), "admin", true);
        return map(asset, true);
    }

    @Transactional
    public Map<String, Object> adminUpdate(String externalId, Map<String, Object> body) {
        MediaAsset asset = assets.findByExternalId(externalId)
                .orElseThrow(() -> new NotFoundException("media_not_found"));
        if (body.containsKey("title")) {
            String title = String.valueOf(body.get("title")).trim();
            if (!title.isBlank()) asset.setTitle(title.length() <= 160 ? title : title.substring(0, 160));
        }
        if (body.containsKey("mode")) {
            String mode = String.valueOf(body.get("mode")).trim();
            if (!Set.of("media", "download").contains(mode)) throw new IllegalArgumentException("media_mode_invalid");
            asset.setMode(mode);
        }
        if (body.containsKey("access")) {
            String access = String.valueOf(body.get("access")).trim();
            if (!Set.of("public", "restricted").contains(access)) throw new IllegalArgumentException("media_access_invalid");
            asset.setAccess(access);
        }
        if (body.containsKey("approved")) {
            asset.setApproved(Boolean.parseBoolean(String.valueOf(body.get("approved"))));
        }
        return map(assets.save(asset), true);
    }

    @Transactional
    public Map<String, Object> adminDelete(String externalId) {
        MediaAsset asset = assets.findByExternalId(externalId)
                .orElseThrow(() -> new NotFoundException("media_not_found"));
        try {
            Files.deleteIfExists(resolveStoragePath(asset.getStorageKey()));
        } catch (IOException ignored) {
            // File may already be gone; the DB row is the source of truth.
        }
        assets.delete(asset);
        return Map.of("ok", true);
    }

    @Transactional
    public Map<String, Object> approve(String externalId, boolean approved) {
        MediaAsset asset = assets.findByExternalId(externalId)
                .orElseThrow(() -> new NotFoundException("media_not_found"));
        asset.setApproved(approved);
        return map(assets.save(asset), true);
    }

    // ------------------------------------------------------------------
    // Publisher surface
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> publisherUpload(MultipartFile file, Map<String, Object> meta, Long publisherId) {
        User publisher = users.findById(publisherId).orElseThrow(() -> new IllegalArgumentException("user_not_found"));
        if (!publisher.isPublisher()) throw new NotFoundException("publisher_required");
        MediaAsset asset = store(file, meta, publisher.getUserId(), "publisher", false);
        return map(asset, true);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> publisherList(Long publisherId, int page, int size) {
        Page<MediaAsset> data = assets.findByUploadedByUserIdOrderByCreatedAtDescIdDesc(publisherId,
                PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 60))));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", data.getContent().stream().map(a -> map(a, true)).toList());
        result.put("total", data.getTotalElements());
        return result;
    }

    // ------------------------------------------------------------------
    // Serving
    // ------------------------------------------------------------------

    /** Resolve an asset for serving; enforces access + approval rules. */
    @Transactional
    public MediaAsset resolveForServing(String storageKey, Long viewerId, boolean viewerAdmin, boolean download) {
        MediaAsset asset = assets.findByStorageKey(storageKey)
                .orElseThrow(() -> new NotFoundException("media_not_found"));
        boolean owner = viewerId != null && viewerId.equals(asset.getUploadedByUserId());
        if (!asset.isApproved() && !viewerAdmin && !owner) {
            throw new NotFoundException("media_not_found");
        }
        if ("restricted".equals(asset.getAccess()) && viewerId == null && asset.isApproved()) {
            throw new IllegalArgumentException("authentication_required");
        }
        if (download) {
            asset.setDownloadCount(asset.getDownloadCount() + 1);
            assets.save(asset);
        }
        return asset;
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private MediaAsset store(MultipartFile file, Map<String, Object> meta, Long uploaderId, String role, boolean approved) {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("media_file_required");
        long maxBytes = Math.max(1, maxAssetSizeMb) * 1024L * 1024L;
        if (file.getSize() > maxBytes) throw new IllegalArgumentException("media_file_too_large");

        String original = Optional.ofNullable(file.getOriginalFilename()).orElse("file");
        String safeOriginal = original.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (safeOriginal.length() > 255) safeOriginal = safeOriginal.substring(safeOriginal.length() - 255);

        String contentType = file.getContentType() == null ? "application/octet-stream" : file.getContentType();
        String kind = classify(contentType, safeOriginal);

        String title = meta == null ? null : String.valueOf(meta.getOrDefault("title", "")).trim();
        if (title == null || title.isBlank()) title = safeOriginal;
        if (title.length() > 160) title = title.substring(0, 160);

        String mode = meta == null || meta.get("mode") == null ? "media" : String.valueOf(meta.get("mode")).trim();
        if (!Set.of("media", "download").contains(mode)) mode = "media";
        String access = meta == null || meta.get("access") == null ? "public" : String.valueOf(meta.get("access")).trim();
        if (!Set.of("public", "restricted").contains(access)) access = "public";

        String extension = "";
        int dot = safeOriginal.lastIndexOf('.');
        if (dot > 0 && dot < safeOriginal.length() - 1) extension = safeOriginal.substring(dot + 1).toLowerCase();
        String storageKey = "asset-" + randomToken(18) + (extension.isEmpty() ? "" : "." + extension);

        try {
            Path dir = Path.of(assetsDir);
            Files.createDirectories(dir);
            Path target = dir.resolve(storageKey);
            Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
            MediaAsset asset = assets.save(MediaAsset.builder()
                    .title(title)
                    .originalFilename(safeOriginal)
                    .storageKey(storageKey)
                    .contentType(contentType)
                    .sizeBytes(file.getSize())
                    .kind(kind)
                    .mode(mode)
                    .access(access)
                    .approved(approved)
                    .uploadedByUserId(uploaderId)
                    .uploadedByRole(role)
                    .build());
            asset.setCreatedAt(Instant.now());
            return assets.save(asset);
        } catch (IOException e) {
            throw new IllegalStateException("media_store_failed", e);
        }
    }

    private static String classify(String contentType, String filename) {
        String ct = contentType == null ? "" : contentType.toLowerCase();
        if (ct.startsWith("image/")) return "image";
        if (ct.startsWith("video/")) return "video";
        if (ct.startsWith("audio/")) return "audio";
        String lower = filename.toLowerCase();
        if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".gif") || lower.endsWith(".webp") || lower.endsWith(".svg")) return "image";
        if (lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mov") || lower.endsWith(".mkv")) return "video";
        if (lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".ogg")) return "audio";
        return "file";
    }

    private static String randomToken(int length) {
        StringBuilder token = new StringBuilder(length);
        for (int i = 0; i < length; i++) token.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return token.toString();
    }

    public Map<String, Object> map(MediaAsset asset, boolean includeAdmin) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", asset.getExternalId());
        m.put("title", asset.getTitle());
        m.put("filename", asset.getOriginalFilename());
        m.put("url", "/media-assets/" + asset.getStorageKey());
        m.put("download_url", "/media-assets/" + asset.getStorageKey() + "?download=1");
        m.put("content_type", asset.getContentType());
        m.put("size", asset.getSizeBytes());
        m.put("kind", asset.getKind());
        m.put("mode", asset.getMode());
        m.put("access", asset.getAccess());
        m.put("created_at", asset.getCreatedAt() == null ? null : asset.getCreatedAt().toString());
        if (includeAdmin) {
            m.put("approved", asset.isApproved());
            m.put("uploaded_by", asset.getUploadedByUserId());
            m.put("uploaded_by_role", asset.getUploadedByRole());
            m.put("download_count", asset.getDownloadCount());
        }
        return m;
    }
}
