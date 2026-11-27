package com.rayler.media;

import com.rayler.domain.media.MediaAsset;
import com.rayler.domain.user.User;
import com.rayler.security.CurrentUser;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Media & Storage endpoints.
 *
 * Admin + publisher uploads happen under /v1; public serving happens under
 * /media-assets/{key} with full HTTP Range support (video streaming) and an
 * optional ?download=1 force-download switch.
 */
@RestController
public class MediaAssetController {

    private final MediaAssetService media;
    private final CurrentUser current;

    public MediaAssetController(MediaAssetService media, CurrentUser current) {
        this.media = media; this.current = current;
    }

    // ------------------------------------------------------------------
    // Admin console
    // ------------------------------------------------------------------

    @GetMapping("/v1/admin/media")
    @MiraAuthorize(roles = {"admin", "superuser", "owner"})
    public Map<String, Object> adminList(@RequestParam(required = false) String q,
                                         @RequestParam(required = false) String kind,
                                         @RequestParam(required = false, defaultValue = "0") Integer page,
                                         @RequestParam(required = false, defaultValue = "20") Integer size) {
        current.requireAdmin();
        return media.adminList(q, kind, page == null ? 0 : page, size == null ? 20 : size);
    }

    @PostMapping("/v1/admin/media")
    @MiraAuthorize(roles = {"admin", "superuser", "owner"})
    public Map<String, Object> adminUpload(@RequestPart("file") MultipartFile file,
                                           @RequestParam(required = false) String title,
                                           @RequestParam(required = false) String mode,
                                           @RequestParam(required = false) String access) {
        long adminId = current.requireAdmin().getUserId();
        return media.adminUpload(file, Map.of(
                "title", title == null ? "" : title,
                "mode", mode == null ? "media" : mode,
                "access", access == null ? "public" : access), adminId);
    }

    @PatchMapping("/v1/admin/media/{externalId}")
    @MiraAuthorize(roles = {"admin", "superuser", "owner"})
    public Map<String, Object> adminUpdate(@PathVariable String externalId, @RequestBody Map<String, Object> body) {
        current.requireAdmin();
        return media.adminUpdate(externalId, body);
    }

    @PostMapping("/v1/admin/media/{externalId}/approve")
    @MiraAuthorize(roles = {"admin", "superuser", "owner"})
    public Map<String, Object> approve(@PathVariable String externalId,
                                       @RequestBody(required = false) Map<String, Object> body) {
        current.requireAdmin();
        boolean approved = body == null || Boolean.parseBoolean(String.valueOf(body.getOrDefault("approved", true)));
        return media.approve(externalId, approved);
    }

    @DeleteMapping("/v1/admin/media/{externalId}")
    @MiraAuthorize(roles = {"admin", "superuser", "owner"})
    public Map<String, Object> adminDelete(@PathVariable String externalId) {
        current.requireAdmin();
        return media.adminDelete(externalId);
    }

    // ------------------------------------------------------------------
    // Publisher surface
    // ------------------------------------------------------------------

    @GetMapping("/v1/publisher/media")
    @MiraAuthorize(roles = {"user"})
    public Map<String, Object> publisherList(@RequestParam(required = false, defaultValue = "0") Integer page,
                                             @RequestParam(required = false, defaultValue = "20") Integer size) {
        User user = current.requireUser();
        if (!user.isPublisher()) throw new IllegalArgumentException("publisher_required");
        return media.publisherList(user.getUserId(), page == null ? 0 : page, size == null ? 20 : size);
    }

    @PostMapping("/v1/publisher/media")
    @MiraAuthorize(roles = {"user"})
    public Map<String, Object> publisherUpload(@RequestPart("file") MultipartFile file,
                                               @RequestParam(required = false) String title,
                                               @RequestParam(required = false) String mode,
                                               @RequestParam(required = false) String access) {
        User user = current.requireUser();
        if (!user.isPublisher()) throw new IllegalArgumentException("publisher_required");
        return media.publisherUpload(file, Map.of(
                "title", title == null ? "" : title,
                "mode", mode == null ? "media" : mode,
                "access", access == null ? "public" : access), user.getUserId());
    }

    // ------------------------------------------------------------------
    // Public serving with HTTP Range support
    // ------------------------------------------------------------------

    @GetMapping("/media-assets/{key}")
    public ResponseEntity<?> serve(
            @PathVariable String key,
            @RequestParam(name = "download", required = false, defaultValue = "false") boolean download,
            HttpServletRequest request) {
        Long viewerId;
        boolean viewerAdmin;
        try {
            User viewer = current.requireUser();
            viewerId = viewer.getUserId();
            viewerAdmin = viewer.isAdmin() || viewer.isSuperAdmin() || viewer.isOwner();
        } catch (RuntimeException guest) {
            viewerId = null;
            viewerAdmin = false;
        }
        MediaAsset asset = media.resolveForServing(key, viewerId, viewerAdmin, download);
        Path path = media.resolveStoragePath(asset.getStorageKey());
        if (!Files.exists(path)) return ResponseEntity.notFound().build();

        long totalSize;
        String probedType;
        try {
            totalSize = Files.size(path);
            probedType = Files.probeContentType(path);
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }

        String contentType = asset.getContentType();
        if (contentType == null || contentType.isBlank() || "application/octet-stream".equals(contentType)) {
            contentType = probedType == null ? "application/octet-stream" : probedType;
        }
        boolean forceDownload = download || "download".equals(asset.getMode());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(contentType));
        if (forceDownload) {
            headers.setContentDisposition(org.springframework.http.ContentDisposition.attachment()
                    .filename(asset.getOriginalFilename() == null ? asset.getStorageKey() : asset.getOriginalFilename())
                    .build());
        } else {
            headers.setContentDisposition(org.springframework.http.ContentDisposition.inline().build());
        }
        headers.setCacheControl("public, max-age=86400");
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");

        org.springframework.core.io.Resource resource = new org.springframework.core.io.FileSystemResource(path);
        String rangeHeader = request.getHeader(HttpHeaders.RANGE);

        if (rangeHeader != null && rangeHeader.startsWith("bytes=") && !forceDownload) {
            try {
                String[] ranges = rangeHeader.substring(6).split("-");
                long start = Long.parseLong(ranges[0].trim());
                long end = ranges.length > 1 && !ranges[1].isBlank()
                        ? Math.min(Long.parseLong(ranges[1].trim()), totalSize - 1)
                        : totalSize - 1;
                if (start > end || start >= totalSize) {
                    return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                            .header(HttpHeaders.CONTENT_RANGE, "bytes */" + totalSize).build();
                }
                org.springframework.core.io.support.ResourceRegion region =
                        new org.springframework.core.io.support.ResourceRegion(resource, start, end - start + 1);
                return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT).headers(headers).body(region);
            } catch (NumberFormatException e) {
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + totalSize).build();
            }
        }
        headers.setContentLength(totalSize);
        return ResponseEntity.ok().headers(headers).body(resource);
    }
}
