
package com.rayler.tutorial;

import com.rayler.domain.user.User;
import com.rayler.security.CurrentUser;
import com.rayler.media.MediaStorageService;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class TutorialVideoController {

    private final TutorialVideoService service;
    private final CurrentUser current;
    private final MediaStorageService media;

    public TutorialVideoController(
            TutorialVideoService service,
            CurrentUser current,
            MediaStorageService media
    ) {
        this.service = service;
        this.current = current;
        this.media = media;
    }

    /*
     * USER
     * GET /v1/account/tutorials
     * GET /v1/tutorials/mine
     */

    @GetMapping({
            "/v1/account/tutorials",
            "/v1/tutorials/mine"
    })
    public List<Map<String, Object>> mine() {
        Long userId = current.requireUserId();
        return service.mine(userId);
    }

    /*
     * ADMIN - GLOBAL COMPATIBILITY
     * GET /v1/admin/tutorials?product=PRODUCT_CODE
     */

    @GetMapping("/v1/admin/tutorials")
    public Map<String, Object> adminListAll(
            @RequestParam("product") String product
    ) {
        current.requireAdmin();

        return Map.of(
                "items",
                service.adminListAll(product)
        );
    }

    /*
     * ADMIN - MULTIPART CREATE
     * POST /v1/admin/tutorials
     */

    @PostMapping(
            value = "/v1/admin/tutorials",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public Map<String, Object> adminCreate(
            @RequestParam("product") String product,
            @RequestParam("title") String title,
            @RequestParam(value = "caption", required = false) String caption,
            @RequestParam(value = "sortOrder", defaultValue = "0") int sortOrder,
            @RequestParam("video") MultipartFile video
    ) {
        User actor = current.requireAdmin();

        if (video == null || video.isEmpty()) {
            throw new IllegalArgumentException("tutorial_video_required");
        }

        String storedPath = media.storeTutorialVideo(
                video,
                actor.getUserId()
        );

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title_fa", title);
        body.put("title_en", title);
        body.put("caption_fa", caption);
        body.put("caption_en", caption);
        body.put("video_url", storedPath);
        body.put("sort_order", sortOrder);
        body.put("status", "published");

        try {
            return service.create(
                    product,
                    body,
                    actor.getExternalId()
            );
        } catch (RuntimeException failure) {
            media.deleteManaged(storedPath);
            throw failure;
        }
    }

    /*
     * ADMIN - VIDEO UPLOAD
     * POST /v1/admin/tutorials/media
     */

    @PostMapping(
            value = "/v1/admin/tutorials/media",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public Map<String, Object> upload(
            @RequestParam("file") MultipartFile file
    ) {
        User actor = current.requireAdmin();

        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("tutorial_video_required");
        }

        String url = media.storeTutorialVideo(
                file,
                actor.getUserId()
        );

        return Map.of("url", url);
    }

    /**
     * ADMIN - TUTORIAL THUMBNAIL UPLOAD
     * POST /v1/admin/tutorials/thumbnail
     */
    @PostMapping(value = "/v1/admin/tutorials/thumbnail", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadThumbnail(@RequestParam("file") MultipartFile file) {
        User actor = current.requireAdmin();
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("tutorial_thumbnail_required");
        String url = media.storeImage(file, "tutorial-thumb", actor.getUserId());
        return Map.of("url", url);
    }

    /*
     * ADMIN - PRODUCT SCOPED API
     */

    @GetMapping("/v1/admin/products/{productCode}/tutorials")
    public List<Map<String, Object>> adminList(
            @PathVariable String productCode
    ) {
        current.requireAdmin();

        return service.adminList(productCode);
    }

    @PostMapping("/v1/admin/products/{productCode}/tutorials")
    public Map<String, Object> create(
            @PathVariable String productCode,
            @RequestBody Map<String, Object> body
    ) {
        User actor = current.requireAdmin();

        return service.create(
                productCode,
                body,
                actor.getExternalId()
        );
    }

    @PatchMapping(
            "/v1/admin/products/{productCode}/tutorials/{videoId}"
    )
    public Map<String, Object> update(
            @PathVariable String productCode,
            @PathVariable String videoId,
            @RequestBody Map<String, Object> body
    ) {
        current.requireAdmin();

        return service.update(
                productCode,
                videoId,
                body
        );
    }

    @DeleteMapping(
            "/v1/admin/products/{productCode}/tutorials/{videoId}"
    )
    public Map<String, Object> delete(
            @PathVariable String productCode,
            @PathVariable String videoId
    ) {
        current.requireAdmin();

        service.delete(productCode, videoId);

        return Map.of("ok", true);
    }
}
