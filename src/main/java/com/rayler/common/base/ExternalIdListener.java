package com.rayler.common.base;

import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import java.util.UUID;

public class ExternalIdListener {

    @PrePersist @PreUpdate
    void ensureExternalId(Object entity) {
        try {
            String value = (String) entity.getClass().getMethod("getExternalId").invoke(entity);
            if (value == null || value.isBlank()) {
                entity.getClass().getMethod("setExternalId", String.class)
                        .invoke(entity, UUID.randomUUID().toString().replace("-", ""));
            }
        } catch (NoSuchMethodException ignored) {
            // entity ای که externalId ندارد — کاری لازم نیست
        } catch (Exception e) {
            throw new IllegalStateException("could not initialize external_id", e);
        }
    }
}