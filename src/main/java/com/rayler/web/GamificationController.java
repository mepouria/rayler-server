package com.rayler.web;

import com.rayler.gamification.ArenaService;
import com.rayler.security.CurrentUser;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * User-facing Arena endpoints (the progression hub shown as "آرنا" in the UI).
 */
@RestController
@RequestMapping("/v1/gamification")
public class GamificationController {

    private final ArenaService arena;
    private final CurrentUser current;

    public GamificationController(ArenaService arena, CurrentUser current) {
        this.arena = arena; this.current = current;
    }

    /** Full progression profile: level, rank, badges (secret when locked), tasks, rewards. */
    @GetMapping("/me")
    public Map<String, Object> me() {
        return arena.fullProfile(current.requireUserId());
    }

    /** Rank ladder + unlock catalogs (also usable for logged-out previews). */
    @GetMapping("/catalog")
    public Map<String, Object> catalog() {
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("ranks", arena.rankLadder(0));
        result.put("level_curve", Map.of(
                "base", arena.setting(ArenaService.LEVEL_BASE, 45L),
                "exponent_percent", arena.setting(ArenaService.LEVEL_EXPONENT, 118L)));
        return result;
    }

    /** Recent XP events (toast feed). `after` is the last seen event id. */
    @GetMapping("/feed")
    public Map<String, Object> feed(@RequestParam(required = false) Long after,
                                    @RequestParam(required = false, defaultValue = "10") Integer limit) {
        return Map.of("items", arena.feed(current.requireUserId(), after, limit == null ? 10 : limit));
    }

    /** Equip up to two earned badges (pass an empty list to clear the showcase). */
    @PostMapping("/equip")
    public Map<String, Object> equip(@RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<String> keys = (List<String>) body.get("badges");
        if (keys == null) keys = (List<String>) body.get("keys");
        return arena.equipBadges(current.requireUserId(), keys);
    }

    /** Profile customization: banner / character / frame. */
    @PostMapping("/customize")
    public Map<String, Object> customize(@RequestBody Map<String, Object> body) {
        String bannerKey = text(body.get("banner_key"));
        String bannerUrl = text(body.get("banner_url"));
        String characterKey = text(body.get("character_key"));
        String frameKey = text(body.get("frame_key"));
        return arena.customize(current.requireUserId(), bannerKey, bannerUrl, characterKey, frameKey);
    }

    /** Secret easter-egg trigger. */
    @PostMapping("/easter-egg")
    public Map<String, Object> easterEgg(@RequestBody Map<String, Object> body) {
        return arena.easterEgg(current.requireUserId(), text(body.get("code")));
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }
}
