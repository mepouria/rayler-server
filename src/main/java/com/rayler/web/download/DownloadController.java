package com.rayler.web.download;

import com.rayler.download.DownloadService;
import com.rayler.security.CurrentUser;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/v1/download")
public class DownloadController {

    private final DownloadService downloads;
    private final CurrentUser currentUser;

    public DownloadController(DownloadService downloads, CurrentUser currentUser) {
        this.downloads = downloads;
        this.currentUser = currentUser;
    }

    @PostMapping
    public ResponseEntity<?> request(@RequestBody Map<String, String> body) {
        String productCode = body.getOrDefault("product_id", body.get("productCode"));
        String version = body.get("version");
        String hwid = body.get("hwid");
        return ResponseEntity.ok(downloads.requestDownload(
                productCode, version, hwid, currentUser.requireUserId(), body.get("purpose")
        ));
    }

    @GetMapping("/file")
    public ResponseEntity<Resource> file(@RequestParam("token") String token) {
        Long userId = null;
        try {
            userId = currentUser.requireUserId();
        } catch (Exception ignored) {
            // short-lived token authorizes download
        }
        DownloadService.DownloadedFile file = downloads.openFile(token, userId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.filename() + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(file.resource());
    }

    /** Streams the optional Windows setup installer attached to a launcher release. */
    @GetMapping("/setup")
    public ResponseEntity<Resource> setup(@RequestParam("token") String token) {
        Long userId = null;
        try {
            userId = currentUser.requireUserId();
        } catch (Exception ignored) {
            // short-lived token authorizes download
        }
        DownloadService.DownloadedFile file = downloads.openSetupFile(token, userId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.filename() + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(file.resource());
    }

    /** Streams the optional MSI fallback installer (shows real installer errors). */
    @GetMapping("/setup-msi")
    public ResponseEntity<Resource> setupMsi(@RequestParam("token") String token) {
        Long userId = null;
        try {
            userId = currentUser.requireUserId();
        } catch (Exception ignored) {
            // short-lived token authorizes download
        }
        DownloadService.DownloadedFile file = downloads.openSetupMsiFile(token, userId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.filename() + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(file.resource());
    }
}