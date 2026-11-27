package com.rayler.web;

import com.rayler.community.InteractionService;
import com.rayler.security.CurrentUser;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/v1/interactions")
public class InteractionController {
    private final InteractionService service;
    private final CurrentUser current;
    public InteractionController(InteractionService service, CurrentUser current) {
        this.service = service; this.current = current;
    }

    private Long viewerId() {
        try { return current.requireUserId(); } catch (RuntimeException ignored) { return null; }
    }

    @GetMapping("/{type}/{id}")
    public Map<String,Object> stats(@PathVariable String type, @PathVariable String id) {
        return service.stats(type, id, viewerId());
    }

    @PostMapping("/{type}/{id}")
    public Map<String,Object> toggle(@PathVariable String type, @PathVariable String id) {
        return service.toggle(type, id, current.requireUserId());
    }
}
