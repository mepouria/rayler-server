package com.rayler.tutorial;

import com.rayler.security.CurrentUser;
import com.rayler.media.MediaStorageService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Product learning pages (redesigned tutorial system).
 *
 * User endpoints:
 *   GET /v1/learning/products              - entitled products + learning availability
 *   GET /v1/learning/products/{code}       - published learning page (active license required)
 *
 * Admin endpoints:
 *   GET  /v1/admin/learning                - all products + learning page status
 *   GET  /v1/admin/learning/{code}         - learning page editor payload
 *   PUT  /v1/admin/learning/{code}         - create/update learning page
 *   POST /v1/admin/learning/media          - media upload (images + MP4/WebM)
 */
@RestController
public class LearningPageController {

    private final LearningPageService service;
    private final CurrentUser current;
    private final MediaStorageService media;

    public LearningPageController(LearningPageService service, CurrentUser current, MediaStorageService media) {
        this.service = service;
        this.current = current;
        this.media = media;
    }

    // ------------------- user -------------------

    @GetMapping("/v1/learning/products")
    public List<Map<String, Object>> entitledProducts() {
        return service.entitledProducts(current.requireUserId());
    }

    @GetMapping("/v1/learning/products/{code}")
    public Map<String, Object> learningPage(@PathVariable String code) {
        return service.learningPage(current.requireUserId(), code);
    }

    // ------------------- admin -------------------

    @GetMapping("/v1/admin/learning")
    public List<Map<String, Object>> adminList() {
        current.requireAdmin();
        return service.adminList();
    }

    @GetMapping("/v1/admin/learning/{code}")
    public Map<String, Object> adminGet(@PathVariable String code) {
        current.requireAdmin();
        return service.adminGet(code);
    }

    @PutMapping("/v1/admin/learning/{code}")
    public Map<String, Object> adminSave(@PathVariable String code, @RequestBody Map<String, Object> body) {
        var admin = current.requireAdmin();
        return service.adminSave(code, body, admin.getUserId());
    }

    @PostMapping(value = "/v1/admin/learning/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadMedia(@RequestPart("file") MultipartFile file) {
        var admin = current.requireAdmin();
        return service.uploadMedia(file, admin.getUserId());
    }
}
