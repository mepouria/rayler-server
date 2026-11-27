package com.rayler.web.admin;

import com.rayler.domain.admin.AdminAuditEvent;
import com.rayler.domain.admin.AdminAuditEventRepository;
import com.rayler.security.CurrentUser;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/v1/admin/audit")
public class AdminAuditController {
    private final AdminAuditEventRepository events;
    private final CurrentUser currentUser;

    public AdminAuditController(AdminAuditEventRepository events, CurrentUser currentUser) {
        this.events = events;
        this.currentUser = currentUser;
    }

    /** Audit logs are strictly superuser-level; supports multi-field and time-window filtering. */
    @GetMapping
    public Map<String,Object> list(@RequestParam(required = false) String action,
                                   @RequestParam(required = false) String actor,
                                   @RequestParam(required = false) String target,
                                   @RequestParam(required = false) String q,
                                   @RequestParam(required = false) String from,
                                   @RequestParam(required = false) String to,
                                   @RequestParam(defaultValue = "50") int limit,
                                   @RequestParam(defaultValue = "0") int offset) {
        currentUser.requireAdmin();
        int safeLimit = Math.max(1, Math.min(limit, 200));
        int safeOffset = Math.max(0, offset);
        Instant fromInstant = parseInstant(from, "audit_from_invalid");
        Instant toInstant = parseInstant(to, "audit_to_invalid");
        if (fromInstant != null && toInstant != null && toInstant.isBefore(fromInstant)) {
            throw new IllegalArgumentException("audit_period_invalid");
        }
        Specification<AdminAuditEvent> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            addContains(predicates, cb, root.get("action"), action);
            addContains(predicates, cb, root.get("actorId"), actor);
            addContains(predicates, cb, root.get("targetType"), target);
            if (fromInstant != null) predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromInstant));
            if (toInstant != null) predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), toInstant));
            if (q != null && !q.isBlank()) {
                String pattern = "%" + q.trim().toLowerCase(java.util.Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("action")), pattern),
                        cb.like(cb.lower(root.get("actorId")), pattern),
                        cb.like(cb.lower(root.get("targetType")), pattern),
                        cb.like(cb.lower(root.get("targetId")), pattern),
                        cb.like(cb.lower(root.get("detailsJson")), pattern),
                        cb.like(cb.lower(root.get("correlationId")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        PageRequest pageable = PageRequest.of(safeOffset / safeLimit, safeLimit,
                Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<AdminAuditEvent> page = events.findAll(spec, pageable);
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("items", page.getContent().stream().map(this::map).toList());
        result.put("total", page.getTotalElements());
        result.put("limit", safeLimit);
        result.put("offset", safeOffset);
        return result;
    }

    private static void addContains(List<Predicate> predicates, jakarta.persistence.criteria.CriteriaBuilder cb,
                                    jakarta.persistence.criteria.Path<String> field, String value) {
        if (value != null && !value.isBlank()) {
            predicates.add(cb.like(cb.lower(field), "%" + value.trim().toLowerCase(java.util.Locale.ROOT) + "%"));
        }
    }

    private static Instant parseInstant(String raw, String code) {
        if (raw == null || raw.isBlank()) return null;
        try { return Instant.parse(raw); }
        catch (RuntimeException ex) { throw new IllegalArgumentException(code); }
    }

    private Map<String,Object> map(AdminAuditEvent event) {
        Map<String,Object> row = new LinkedHashMap<>();
        row.put("id", event.getExternalId());
        row.put("actorType", event.getActorType());
        row.put("actorId", event.getActorId());
        row.put("action", event.getAction());
        row.put("targetType", event.getTargetType());
        row.put("targetId", event.getTargetId());
        row.put("detailsJson", event.getDetailsJson());
        row.put("correlationId", event.getCorrelationId());
        row.put("createdAt", event.getCreatedAt() == null ? null : event.getCreatedAt().toString());
        return row;
    }
}
