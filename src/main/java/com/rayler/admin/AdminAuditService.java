package com.rayler.admin;

import com.rayler.domain.admin.AdminAuditEvent;
import com.rayler.domain.admin.AdminAuditEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

@Service
public class AdminAuditService {
    private final AdminAuditEventRepository repository;
    private final JsonMapper json;

    public AdminAuditService(AdminAuditEventRepository repository, JsonMapper json) {
        this.repository = repository;
        this.json = json;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String actorId, String action, String targetType, String targetId, Map<String, ?> details) {
        try {
            String detailsJson = json.writeValueAsString(details == null ? Map.of() : details);
            repository.save(AdminAuditEvent.builder()
                    .actorType("admin")
                    .actorId(actorId)
                    .action(action)
                    .targetType(targetType)
                    .targetId(targetId)
                    .detailsJson(detailsJson)
                    .build());
        } catch (Exception e) {
            throw new IllegalStateException("admin_audit_write_failed", e);
        }
    }
}
