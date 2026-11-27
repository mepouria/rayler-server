package com.rayler.ads;

import com.rayler.security.CurrentUser;
import com.rayler.security.ViewerIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Public ad endpoints: creative delivery + view/click tracking (guests included). */
@RestController
@RequestMapping("/v1/ads")
public class AdController {

    private final AdService ads;
    private final CurrentUser current;

    public AdController(AdService ads, CurrentUser current) {
        this.ads = ads; this.current = current;
    }

    /** Active campaigns for a placement ("topbar" | "footer" | "inline" | "video"). */
    @GetMapping
    public Map<String, Object> active(@RequestParam String placement,
                                      @RequestParam(required = false) String page) {
        return ads.activeFor(placement, page);
    }

    /** Confirm a real (client-verified visible) impression. */
    @PostMapping("/{id}/view")
    public Map<String, Object> view(@PathVariable Long id,
                                    @RequestBody(required = false) Map<String, Object> body,
                                    HttpServletRequest request) {
        Long viewerId = optionalUserId();
        return ads.recordView(id, ViewerIdFilter.viewerKey(request, viewerId),
                text(body == null ? null : body.get("context_type")),
                text(body == null ? null : body.get("context_id")));
    }

    /** Track a click. */
    @PostMapping("/{id}/click")
    public Map<String, Object> click(@PathVariable Long id,
                                     @RequestBody(required = false) Map<String, Object> body,
                                     HttpServletRequest request) {
        Long viewerId = optionalUserId();
        return ads.recordClick(id, ViewerIdFilter.viewerKey(request, viewerId),
                text(body == null ? null : body.get("context_type")),
                text(body == null ? null : body.get("context_id")));
    }

    private Long optionalUserId() {
        try { return current.requireUserId(); } catch (RuntimeException ignored) { return null; }
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }
}
