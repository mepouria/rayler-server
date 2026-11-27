package com.rayler.web.news;

import com.rayler.news.NewsService;
import com.rayler.media.MediaStorageService;
import com.rayler.security.CurrentUser;
import com.rayler.settings.SettingsService;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/v1/admin/news")
@MiraAuthorize(roles = {"admin", "superuser"})
public class AdminNewsController {
    private final NewsService news;
    private final CurrentUser current;
    private final SettingsService settings;
    private final MediaStorageService media;
    public AdminNewsController(NewsService news, CurrentUser current, SettingsService settings, MediaStorageService media) {
        this.news = news; this.current = current; this.settings = settings; this.media = media;
    }

    /** Upload an image or native MP4/WebM video for Intel posts. */
    @PostMapping(value = "/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> uploadMedia(@RequestParam("file") MultipartFile file) {
        current.requireAdmin();
        return ResponseEntity.ok(Map.of("url", media.storeIntelMedia(file)));
    }

    /** Defaults available to all admins; only superusers can edit the global settings. */
    @GetMapping("/settings")
    public ResponseEntity<?> settingsDefaults() {
        current.requireAdmin();
        return ResponseEntity.ok(Map.of(
                "news_comments_enabled_by_default", settings.isOn(SettingsService.NEWS_COMMENTS_ENABLED_BY_DEFAULT),
                "news_comments_require_approval", settings.isOn(SettingsService.NEWS_COMMENTS_REQUIRE_APPROVAL)
        ));
    }

    @GetMapping
    public ResponseEntity<?> list(@RequestParam(required = false) String q,
                                  @RequestParam(required = false) String status,
                                  @RequestParam(required = false) String publisher,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "30") int size) {
        current.requireAdmin(); return ResponseEntity.ok(news.adminList(q, status, publisher, page, size));
    }
    @GetMapping("/{id}")
    public ResponseEntity<?> detail(@PathVariable Long id) { current.requireAdmin(); return ResponseEntity.ok(news.adminDetail(id)); }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody Map<String, Object> body) {
        var admin = current.requireAdmin(); return ResponseEntity.ok(news.adminSave(body, admin.getUserId(), null));
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        var admin = current.requireAdmin(); return ResponseEntity.ok(news.adminSave(body, admin.getUserId(), id));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<?> status(@PathVariable Long id, @RequestBody Map<String, String> body) {
        current.requireAdmin(); return ResponseEntity.ok(news.adminChangeStatus(id, body.get("status")));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id) {
        current.requireAdmin(); news.adminDelete(id); return ResponseEntity.ok(Map.of("ok", true));
    }

    @GetMapping("/comments")
    public ResponseEntity<?> comments(@RequestParam(required = false) String status,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "30") int size) {
        current.requireAdmin(); return ResponseEntity.ok(news.adminComments(status, page, size));
    }

    @PatchMapping("/comments/{commentId}")
    public ResponseEntity<?> moderate(@PathVariable Long commentId, @RequestBody Map<String, String> body) {
        var admin = current.requireAdmin(); return ResponseEntity.ok(news.moderateComment(commentId, body.get("status"), admin.getUserId()));
    }
}
