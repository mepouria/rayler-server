package com.rayler.admin;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.metamodel.Attribute;
import jakarta.persistence.metamodel.EntityType;
import jakarta.persistence.metamodel.Metamodel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

/**
 * Owner-only database console:
 *  - entity browser: list every JPA entity with its fields, browse rows with
 *    per-field search and field visibility toggles
 *  - SQL console: run arbitrary statements through JdbcTemplate (SELECTs return
 *    rows; anything else requires an explicit confirm flag)
 */
@Service
public class EntityBrowserService {

    private final EntityManagerFactory emf;
    private final EntityManager em;
    private final JdbcTemplate jdbc;

    public EntityBrowserService(EntityManagerFactory emf, EntityManager em, JdbcTemplate jdbc) {
        this.emf = emf; this.em = em; this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------
    // Entity catalog
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Map<String, Object> entities() {
        Metamodel metamodel = emf.getMetamodel();
        List<Map<String, Object>> items = new ArrayList<>();
        for (EntityType<?> entity : metamodel.getEntities()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", entity.getName());
            row.put("table", tableName(entity));
            List<Map<String, Object>> fields = new ArrayList<>();
            for (Attribute<?, ?> attribute : entity.getAttributes()) {
                Map<String, Object> field = new LinkedHashMap<>();
                field.put("name", attribute.getName());
                field.put("type", attribute.getJavaType().getSimpleName());
                field.put("collection", attribute.isCollection());
                field.put("association", attribute.isAssociation());
                fields.add(field);
            }
            fields.sort(Comparator.comparing(f -> String.valueOf(f.get("name"))));
            row.put("fields", fields);
            items.add(row);
        }
        items.sort(Comparator.comparing(e -> String.valueOf(e.get("name"))));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", items.size());
        return result;
    }

    private static String tableName(EntityType<?> entity) {
        try {
            return Optional.ofNullable(entity.getJavaType().getAnnotation(jakarta.persistence.Table.class))
                    .map(jakarta.persistence.Table::name)
                    .orElse(entity.getName().toLowerCase());
        } catch (Exception e) {
            return entity.getName().toLowerCase();
        }
    }

    // ------------------------------------------------------------------
    // Row browser
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Map<String, Object> rows(String entityName, String search, List<String> fields,
                                    int page, int size, String sortField, boolean sortDesc) {
        EntityType<?> entity = resolveEntity(entityName);
        Class<?> javaType = entity.getJavaType();

        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Object> query = (CriteriaQuery<Object>) cb.createQuery((Class) javaType);
        Root<?> root = query.from((Class) javaType);

        // Search across all string attributes (AND of ORs).
        if (search != null && !search.isBlank()) {
            String needle = search.trim().toLowerCase();
            List<Predicate> ors = new ArrayList<>();
            for (Attribute<?, ?> attribute : entity.getAttributes()) {
                if (attribute.getJavaType() == String.class && !attribute.isCollection() && !attribute.isAssociation()) {
                    try {
                        ors.add(cb.like(cb.lower(root.get(attribute.getName())), "%" + needle + "%"));
                    } catch (RuntimeException ignored) { }
                }
            }
            if (!ors.isEmpty()) query.where(cb.or(ors.toArray(new Predicate[0])));
        }

        // Total count.
        CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
        Root<?> countRoot = countQuery.from((Class) javaType);
        if (search != null && !search.isBlank()) {
            String needle = search.trim().toLowerCase();
            List<Predicate> ors = new ArrayList<>();
            for (Attribute<?, ?> attribute : entity.getAttributes()) {
                if (attribute.getJavaType() == String.class && !attribute.isCollection() && !attribute.isAssociation()) {
                    try {
                        ors.add(cb.like(cb.lower(countRoot.get(attribute.getName())), "%" + needle + "%"));
                    } catch (RuntimeException ignored) { }
                }
            }
            if (!ors.isEmpty()) countQuery.where(cb.or(ors.toArray(new Predicate[0])));
        }
        countQuery.select(cb.count(countRoot));
        long total = em.createQuery(countQuery).getSingleResult();

        // Ordering: prefer the requested field, fall back to the id attribute.
        String orderField = sortField != null && !sortField.isBlank() && hasAttribute(entity, sortField)
                ? sortField : idAttribute(entity);
        try {
            query.orderBy(sortDesc ? cb.desc(root.get(orderField)) : cb.asc(root.get(orderField)));
        } catch (RuntimeException ignored) { }

        TypedQuery<Object> typed = em.createQuery(query)
                .setFirstResult(Math.max(0, page) * Math.max(1, size))
                .setMaxResults(Math.max(1, Math.min(size, 100)));

        List<Map<String, Object>> items = new ArrayList<>();
        for (Object row : typed.getResultList()) {
            items.add(rowMap(row, fields));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", total);
        result.put("page", Math.max(0, page));
        result.put("size", Math.max(1, Math.min(size, 100)));
        return result;
    }

    private EntityType<?> resolveEntity(String name) {
        Metamodel metamodel = emf.getMetamodel();
        for (EntityType<?> entity : metamodel.getEntities()) {
            if (entity.getName().equalsIgnoreCase(name)) return entity;
        }
        throw new IllegalArgumentException("entity_not_found");
    }

    private static boolean hasAttribute(EntityType<?> entity, String field) {
        for (Attribute<?, ?> attribute : entity.getAttributes()) {
            if (attribute.getName().equals(field)) return true;
        }
        return false;
    }

    private static String idAttribute(EntityType<?> entity) {
        try {
            return entity.getId(Object.class) != null ? entity.getId(Object.class).getName() : "id";
        } catch (RuntimeException e) {
            return "id";
        }
    }

    private Map<String, Object> rowMap(Object row, List<String> visibleFields) {
        Map<String, Object> item = new LinkedHashMap<>();
        Set<String> visible = visibleFields == null ? null : new HashSet<>(visibleFields);
        for (java.lang.reflect.Field field : row.getClass().getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            if (field.isAnnotationPresent(jakarta.persistence.Transient.class)) continue;
            if (visible != null && !visible.contains(field.getName())) continue;
            field.setAccessible(true);
            try {
                Object value = field.get(row);
                item.put(field.getName(), renderValue(value));
            } catch (IllegalAccessException ignored) {
            }
        }
        return item;
    }

    private static Object renderValue(Object value) {
        if (value == null) return null;
        if (value instanceof Instant instant) return instant.toString();
        if (value instanceof byte[] bytes) return "<binary " + bytes.length + " bytes>";
        if (value instanceof String text) return text.length() > 300 ? text.substring(0, 300) + "…" : text;
        if (value instanceof Double || value instanceof Float) return value;
        if (value instanceof Number || value instanceof Boolean || value instanceof java.time.temporal.Temporal) {
            return String.valueOf(value);
        }
        // Nested entities / collections: show a light identifier instead of exploding.
        try {
            Object id = value.getClass().getMethod("getId").invoke(value);
            return "<" + value.getClass().getSimpleName() + " #" + id + ">";
        } catch (Exception e) {
            return "<" + value.getClass().getSimpleName() + ">";
        }
    }

    // ------------------------------------------------------------------
    // SQL console
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> executeSql(String sql, boolean confirm) {
        if (sql == null || sql.isBlank()) throw new IllegalArgumentException("sql_required");
        String trimmed = sql.trim().trim();
        if (trimmed.endsWith(";")) trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        if (trimmed.isEmpty()) throw new IllegalArgumentException("sql_required");
        // Reject multi-statement payloads: exactly one statement per run.
        if (trimmed.contains(";")) throw new IllegalArgumentException("sql_multi_statement_not_allowed");

        String lowered = trimmed.toLowerCase();
        boolean select = lowered.startsWith("select") || lowered.startsWith("with");
        boolean explain = lowered.startsWith("explain");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("statement", lowered.startsWith("select") || lowered.startsWith("with") || explain ? "select" : "other");
        long start = System.currentTimeMillis();

        if (select || explain) {
            List<Map<String, Object>> rows = jdbc.queryForList(trimmed);
            List<Map<String, Object>> limited = new ArrayList<>();
            if (rows.size() > 500) {
                limited.addAll(rows.subList(0, 500));
                result.put("truncated", true);
            } else {
                limited.addAll(rows);
            }
            // Render every value safely (arrays, dates, ...).
            List<Map<String, Object>> rendered = new ArrayList<>();
            for (Map<String, Object> row : limited) {
                Map<String, Object> clean = new LinkedHashMap<>();
                row.forEach((key, value) -> clean.put(key, value == null ? null : String.valueOf(value)));
                rendered.add(clean);
            }
            result.put("columns", rendered.isEmpty() ? List.of() : new ArrayList<>(rendered.get(0).keySet()));
            result.put("rows", rendered);
            result.put("row_count", rendered.size());
        } else {
            if (!confirm) {
                throw new IllegalArgumentException("sql_confirm_required");
            }
            int updated = jdbc.update(trimmed);
            result.put("updated", updated);
        }
        result.put("elapsed_ms", System.currentTimeMillis() - start);
        return result;
    }
}
