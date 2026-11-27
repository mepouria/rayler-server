package com.rayler.domain.admin;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface AdminAuditEventRepository extends JpaRepository<AdminAuditEvent, Long>, JpaSpecificationExecutor<AdminAuditEvent> {
}
