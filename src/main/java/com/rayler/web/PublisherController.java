package com.rayler.web;

import com.rayler.domain.user.User;
import com.rayler.news.NewsService;
import com.rayler.security.CurrentUser;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Publisher endpoints. Publishers are content creators: they submit Intel posts
 * (admin approves before publishing) and manage their own media library, with
 * no access to any admin tooling.
 */
@RestController
@RequestMapping("/v1/publisher")
@MiraAuthorize(roles = {"user"})
public class PublisherController {

    private final NewsService news;
    private final CurrentUser current;

    public PublisherController(NewsService news, CurrentUser current) {
        this.news = news; this.current = current;
    }

    private User requirePublisher() {
        User user = current.requireUser();
        if (!user.isPublisher()) throw new IllegalArgumentException("publisher_required");
        return user;
    }

    @GetMapping("/intel")
    public Map<String, Object> listIntel(@RequestParam(required = false, defaultValue = "0") Integer page,
                                         @RequestParam(required = false, defaultValue = "20") Integer size) {
        User publisher = requirePublisher();
        return news.publisherList(publisher.getUserId(), page == null ? 0 : page, size == null ? 20 : size);
    }

    @PostMapping("/intel")
    public Map<String, Object> createIntel(@RequestBody Map<String, Object> body) {
        User publisher = requirePublisher();
        return news.publisherSave(body, publisher.getUserId(), null);
    }

    @PutMapping("/intel/{postId}")
    public Map<String, Object> updateIntel(@PathVariable Long postId, @RequestBody Map<String, Object> body) {
        User publisher = requirePublisher();
        return news.publisherSave(body, publisher.getUserId(), postId);
    }
}
