package com.rayler.web.admin;

import com.rayler.admin.SqlTaskService;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Owner-only SQL task jobs: the owner writes SELECT queries (contract: the
 * result must contain a user_id column) and the scheduler pays the configured
 * Arena rewards to every account in the result, exactly once per job.
 */
@RestController
@RequestMapping("/v1/admin/sql-tasks")
@MiraAuthorize(roles = {"owner"})
public class AdminSqlTaskController {

    private final SqlTaskService service;

    public AdminSqlTaskController(SqlTaskService service) {
        this.service = service;
    }

    @GetMapping
    public Map<String, Object> list() {
        return service.list();
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, Object> body) {
        return service.create(body, null);
    }

    @PutMapping("/{externalId}")
    public Map<String, Object> update(@PathVariable String externalId, @RequestBody Map<String, Object> body) {
        return service.update(externalId, body);
    }

    @DeleteMapping("/{externalId}")
    public Map<String, Object> delete(@PathVariable String externalId) {
        return service.delete(externalId);
    }

    @PostMapping("/{externalId}/run")
    public Map<String, Object> runNow(@PathVariable String externalId) {
        return service.runNow(externalId, null);
    }

    @GetMapping("/{externalId}/runs")
    public Map<String, Object> runs(@PathVariable String externalId,
                                    @RequestParam(required = false, defaultValue = "0") Integer page,
                                    @RequestParam(required = false, defaultValue = "20") Integer size) {
        return service.runHistory(externalId, page == null ? 0 : page, size == null ? 20 : size);
    }

    @GetMapping("/{externalId}/grants")
    public Map<String, Object> grants(@PathVariable String externalId,
                                      @RequestParam(required = false, defaultValue = "0") Integer page,
                                      @RequestParam(required = false, defaultValue = "50") Integer size) {
        return service.grantHistory(externalId, page == null ? 0 : page, size == null ? 50 : size);
    }
}
