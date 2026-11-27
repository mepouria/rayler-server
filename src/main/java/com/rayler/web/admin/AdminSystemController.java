package com.rayler.web.admin;

import com.rayler.admin.EntityBrowserService;
import com.rayler.security.CurrentUser;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Owner-only database tools: the entity browser and the raw SQL console.
 * No superuser, no admin - the owner account exclusively.
 */
@RestController
@RequestMapping("/v1/admin/system")
@MiraAuthorize(roles = {"owner"})
public class AdminSystemController {

    private final EntityBrowserService browser;
    private final CurrentUser current;

    public AdminSystemController(EntityBrowserService browser, CurrentUser current) {
        this.browser = browser; this.current = current;
    }

    // ------------------------------------------------------------------
    // Entities
    // ------------------------------------------------------------------

    @GetMapping("/entities")
    public Map<String, Object> entities() {
        current.requireOwner();
        return browser.entities();
    }

    @GetMapping("/entities/{name}/rows")
    public Map<String, Object> rows(@PathVariable String name,
                                    @RequestParam(required = false) String q,
                                    @RequestParam(required = false) List<String> fields,
                                    @RequestParam(required = false, defaultValue = "0") Integer page,
                                    @RequestParam(required = false, defaultValue = "25") Integer size,
                                    @RequestParam(required = false) String sort,
                                    @RequestParam(required = false, defaultValue = "false") Boolean desc) {
        current.requireOwner();
        return browser.rows(name, q, fields,
                page == null ? 0 : page, size == null ? 25 : size, sort, desc == null ? false : desc);
    }

    // ------------------------------------------------------------------
    // SQL console
    // ------------------------------------------------------------------

    @PostMapping("/sql")
    public Map<String, Object> sql(@RequestBody Map<String, Object> body) {
        current.requireOwner();
        String query = body.get("sql") == null ? null : String.valueOf(body.get("sql"));
        boolean confirm = Boolean.parseBoolean(String.valueOf(body.getOrDefault("confirm", false)));
        return browser.executeSql(query, confirm);
    }
}
