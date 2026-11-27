package com.rayler.web.news;

import com.rayler.news.NewsService;
import com.rayler.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/v1/news")
public class NewsController {
    private final NewsService news;
    private final CurrentUser current;
    public NewsController(NewsService news, CurrentUser current) { this.news = news; this.current = current; }

    @GetMapping
    public ResponseEntity<?> list(@RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "12") int size,
                                  @RequestParam(required = false) String q,
                                  @RequestParam(required = false, name = "game") String game,
                                  @RequestParam(required = false, name = "author") String author,
                                  @RequestParam(defaultValue = "latest") String sort) {
        return ResponseEntity.ok(news.publicList(page, size, q, game, author, sort));
    }

    @GetMapping("/{slug}")
    public ResponseEntity<?> detail(@PathVariable String slug, HttpServletRequest request) {
        Long viewerId;
        try { viewerId = current.requireUserId(); } catch (RuntimeException ignored) { viewerId = null; }
        String viewerKey = viewerId != null ? "u" + viewerId : "ip" + (request == null ? "" : request.getRemoteAddr());
        return ResponseEntity.ok(news.publicDetail(slug, viewerKey));
    }

    @PostMapping("/{slug}/comments")
    public ResponseEntity<?> comment(@PathVariable String slug, @RequestBody Map<String, Object> body) {
        return ResponseEntity.ok(news.addComment(slug, current.requireUserId(), String.valueOf(body.getOrDefault("body", ""))));
    }
}
