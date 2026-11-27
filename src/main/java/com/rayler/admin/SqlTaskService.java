package com.rayler.admin;

import com.rayler.domain.gamification.SqlTaskGrant;
import com.rayler.domain.gamification.SqlTaskGrantRepository;
import com.rayler.domain.gamification.SqlTaskJob;
import com.rayler.domain.gamification.SqlTaskJobRepository;
import com.rayler.domain.gamification.SqlTaskRun;
import com.rayler.domain.gamification.SqlTaskRunRepository;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.NotFoundException;
import com.rayler.gamification.ArenaService;
import com.rayler.notification.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Owner-defined SQL task jobs (the "SQL query task" of the Arena).
 *
 * CONTRACT between the owner and the engine: the query must be a single
 * SELECT (or WITH ... SELECT) whose result set exposes a "user_id" column.
 * Every account found in the result receives the job's XP/RP reward exactly
 * once - the (job, user) pair is persisted in sql_task_grants, so re-running
 * the same query never double-pays. Rewards flow through the standard Arena
 * engine (toast + XP event dedup + level/rank progression).
 *
 * Safety: owner-only endpoints, read-only JDBC connection, single-statement
 * validation, write-keyword blacklist, statement timeout, row cap.
 */
@Service
public class SqlTaskService {

    private static final Logger log = LoggerFactory.getLogger(SqlTaskService.class);
    private static final int MAX_ROWS = 5000;
    private static final int MAX_USERS_PER_RUN = 2000;
    private static final int QUERY_TIMEOUT_SECONDS = 30;
    private static final int MIN_INTERVAL_MINUTES = 5;

    private static final Pattern FORBIDDEN = Pattern.compile(
            "\\b(insert|update|delete|drop|alter|truncate|grant|revoke|copy|vacuum|analyze|analyse|reindex|checkpoint|call|merge|repl)\\b",
            Pattern.CASE_INSENSITIVE);

    private final SqlTaskJobRepository jobs;
    private final SqlTaskGrantRepository grants;
    private final SqlTaskRunRepository runs;
    private final ArenaService arena;
    private final NotificationService notifications;
    private final DataSource dataSource;

    public SqlTaskService(SqlTaskJobRepository jobs, SqlTaskGrantRepository grants,
                          SqlTaskRunRepository runs, ArenaService arena,
                          NotificationService notifications, DataSource dataSource) {
        this.jobs = jobs;
        this.grants = grants;
        this.runs = runs;
        this.arena = arena;
        this.notifications = notifications;
        this.dataSource = dataSource;
    }

    // ------------------------------------------------------------------
    // Scheduler tick: every minute check which jobs are due.
    // ------------------------------------------------------------------

    @Scheduled(fixedDelay = 60_000, initialDelay = 120_000)
    public void tick() {
        List<SqlTaskJob> due = new ArrayList<>();
        for (SqlTaskJob job : jobs.findAllByEnabledTrue()) {
            int interval = Math.max(MIN_INTERVAL_MINUTES, job.getIntervalMinutes());
            if (job.getLastRunAt() == null
                    || job.getLastRunAt().isBefore(Instant.now().minusSeconds(interval * 60L))) {
                due.add(job);
            }
        }
        for (SqlTaskJob job : due) {
            try {
                run(job);
            } catch (RuntimeException e) {
                log.warn("sql task job {} failed: {}", job.getId(), e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------
    // Execution
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> run(SqlTaskJob job) {
        long started = System.currentTimeMillis();
        SqlTaskRun.SqlTaskRunBuilder builder = SqlTaskRun.builder().jobId(job.getId());
        try {
            String sql = normalize(job.getQueryText());
            validateReadOnly(sql);
            QueryResult result = executeReadOnly(sql);
            List<Long> userIds = extractUserIds(result);
            long granted = applyRewards(job, userIds);

            long duration = System.currentTimeMillis() - started;
            job.setLastRunAt(Instant.now());
            job.setLastStatus("ok");
            job.setLastMessage(userIds.size() + " کاربر در خروجی / " + granted + " جایزه جدید");
            job.setLastRows(result.rows().size());
            job.setLastGranted(granted);
            job.setRunCount(job.getRunCount() + 1);
            jobs.save(job);

            runs.save(builder
                    .status("ok")
                    .rowsFound(result.rows().size())
                    .usersGranted(granted)
                    .durationMs(duration)
                    .message("ok")
                    .sampleRows(sample(result.rows()))
                    .build());
            return Map.of("ok", true, "rows", result.rows().size(), "users", userIds.size(), "granted", granted);
        } catch (RuntimeException | SQLException failure) {
            long duration = System.currentTimeMillis() - started;
            String message = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
            job.setLastRunAt(Instant.now());
            job.setLastStatus("error");
            job.setLastMessage(message.length() > 500 ? message.substring(0, 500) : message);
            jobs.save(job);
            runs.save(builder
                    .status("error")
                    .rowsFound(0)
                    .usersGranted(0)
                    .durationMs(duration)
                    .message(message.length() > 500 ? message.substring(0, 500) : message)
                    .build());
            return Map.of("ok", false, "error", message);
        }
    }

    /** Persist the reward for each user in the result set (first time only). */
    private long applyRewards(SqlTaskJob job, List<Long> userIds) {
        long granted = 0;
        for (Long userId : userIds) {
            if (grants.existsByJobIdAndUserId(job.getId(), userId)) continue;
            grants.save(SqlTaskGrant.builder()
                    .jobId(job.getId())
                    .userId(userId)
                    .xpGranted(job.getXpReward())
                    .rpGranted(job.getRpReward())
                    .build());
            arena.award(userId, "sqltask", "sqltask:" + job.getId(),
                    Math.max(0, job.getXpReward()), Math.max(0, job.getRpReward()),
                    "تسک ویژه: " + job.getTitle());
            notifications.create(userId, "arena", "تسک ویژه کامل شد",
                    "«" + job.getTitle() + "» برای حساب تو ثبت شد"
                            + (job.getXpReward() > 0 ? " (+" + job.getXpReward() + " XP)" : "")
                            + (job.getRpReward() > 0 ? " (+" + job.getRpReward() + " RP)" : "") + ".",
                    "/account/arena", "sqltask:" + job.getId() + ":" + userId);
            granted++;
        }
        return granted;
    }

    private record QueryResult(List<Object[]> rows, int userIdColumn) { }

    private QueryResult executeReadOnly(String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            connection.setReadOnly(true);
            connection.setAutoCommit(true);
            try (Statement statement = connection.createStatement()) {
                statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
                statement.setMaxRows(MAX_ROWS);
                try (ResultSet rs = statement.executeQuery(sql)) {
                    ResultSetMetaData meta = rs.getMetaData();
                    int columns = meta.getColumnCount();
                    int userIdColumn = -1;
                    for (int i = 1; i <= columns; i++) {
                        if ("user_id".equalsIgnoreCase(meta.getColumnLabel(i))) {
                            userIdColumn = i;
                            break;
                        }
                    }
                    if (userIdColumn < 0) {
                        throw new IllegalArgumentException("sqltask_result_missing_user_id");
                    }
                    List<Object[]> rows = new ArrayList<>();
                    while (rs.next()) {
                        Object[] row = new Object[columns];
                        for (int i = 1; i <= columns; i++) row[i - 1] = rs.getObject(i);
                        rows.add(row);
                        if (rows.size() >= MAX_ROWS) break;
                    }
                    return new QueryResult(rows, userIdColumn);
                }
            }
        }
    }

    /** Contract enforcement: rewards go to the user_id column, exactly once per job. */
    private List<Long> extractUserIds(QueryResult result) {
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        int index = result.userIdColumn() - 1;
        for (Object[] row : result.rows()) {
            Long id = index < row.length ? asLong(row[index]) : null;
            if (id != null && id > 0) ids.add(id);
            if (ids.size() >= MAX_USERS_PER_RUN) break;
        }
        return new ArrayList<>(ids);
    }

    private static Long asLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number number) return number.longValue();
        try {
            String text = String.valueOf(value).trim();
            if (text.isEmpty()) return null;
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String sample(List<Object[]> rows) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < Math.min(5, rows.size()); i++) {
            if (i > 0) sb.append(',');
            Object[] row = rows.get(i);
            StringBuilder cell = new StringBuilder("[");
            for (int j = 0; j < Math.min(6, row.length); j++) {
                if (j > 0) cell.append(',');
                String value = String.valueOf(row[j]);
                cell.append('"').append(value.length() > 60 ? value.substring(0, 60) : value).append('"');
            }
            cell.append(']');
            sb.append(cell);
        }
        return sb.append(']').toString();
    }

    // ------------------------------------------------------------------
    // Validation
    // ------------------------------------------------------------------

    static String normalize(String query) {
        String sql = query == null ? "" : query.trim();
        if (sql.endsWith(";")) sql = sql.substring(0, sql.length() - 1).trim();
        if (sql.contains(";")) throw new IllegalArgumentException("sqltask_multiple_statements");
        if (sql.isEmpty()) throw new IllegalArgumentException("sqltask_query_empty");
        String lower = sql.toLowerCase(Locale.ROOT);
        if (!(lower.startsWith("select") || lower.startsWith("with"))) {
            throw new IllegalArgumentException("sqltask_only_select");
        }
        if (FORBIDDEN.matcher(lower).find()) {
            throw new IllegalArgumentException("sqltask_forbidden_keyword");
        }
        return sql;
    }

    static void validateReadOnly(String sql) {
        normalize(sql); // belt & suspenders: the scheduler path re-validates too
    }

    // ------------------------------------------------------------------
    // Owner CRUD surface
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Map<String, Object> list() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (SqlTaskJob job : jobs.findAllByOrderByCreatedAtDescIdDesc()) {
            Map<String, Object> row = view(job);
            row.put("grant_count", grants.countByJobId(job.getId()));
            items.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", items.size());
        return result;
    }

    @Transactional
    public Map<String, Object> create(Map<String, Object> body, Long ownerId) {
        SqlTaskJob job = SqlTaskJob.builder().build();
        apply(job, body);
        job.setCreatedByAdminId(ownerId);
        jobs.save(job);
        return view(job);
    }

    @Transactional
    public Map<String, Object> update(String externalId, Map<String, Object> body) {
        SqlTaskJob job = jobs.findByExternalId(externalId).orElseThrow(() -> new NotFoundException("sqltask_not_found"));
        apply(job, body);
        jobs.save(job);
        return view(job);
    }

    @Transactional
    public Map<String, Object> delete(String externalId) {
        SqlTaskJob job = jobs.findByExternalId(externalId).orElseThrow(() -> new NotFoundException("sqltask_not_found"));
        jobs.delete(job);
        return Map.of("ok", true);
    }

    @Transactional
    public Map<String, Object> runNow(String externalId, Long ownerId) {
        SqlTaskJob job = jobs.findByExternalId(externalId).orElseThrow(() -> new NotFoundException("sqltask_not_found"));
        return run(job);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> runHistory(String externalId, int page, int size) {
        SqlTaskJob job = jobs.findByExternalId(externalId).orElseThrow(() -> new NotFoundException("sqltask_not_found"));
        var data = runs.findAllByJobIdOrderByCreatedAtDesc(job.getId(), PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50))));
        List<Map<String, Object>> items = new ArrayList<>();
        for (SqlTaskRun runRow : data.getContent()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", runRow.getId());
            row.put("status", runRow.getStatus());
            row.put("rows_found", runRow.getRowsFound());
            row.put("users_granted", runRow.getUsersGranted());
            row.put("duration_ms", runRow.getDurationMs());
            row.put("message", runRow.getMessage());
            row.put("sample_rows", runRow.getSampleRows());
            row.put("created_at", runRow.getCreatedAt() == null ? null : runRow.getCreatedAt().toString());
            items.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", data.getTotalElements());
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> grantHistory(String externalId, int page, int size) {
        SqlTaskJob job = jobs.findByExternalId(externalId).orElseThrow(() -> new NotFoundException("sqltask_not_found"));
        var data = grants.findAllByJobIdOrderByCreatedAtDesc(job.getId(), PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100))));
        List<Map<String, Object>> items = new ArrayList<>();
        for (SqlTaskGrant grant : data.getContent()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("user_id", grant.getUserId());
            row.put("xp", grant.getXpGranted());
            row.put("rp", grant.getRpGranted());
            row.put("created_at", grant.getCreatedAt() == null ? null : grant.getCreatedAt().toString());
            items.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", data.getTotalElements());
        return result;
    }

    private void apply(SqlTaskJob job, Map<String, Object> body) {
        if (body.containsKey("title")) {
            String title = String.valueOf(body.get("title") == null ? "" : body.get("title")).trim();
            if (title.isEmpty()) throw new IllegalArgumentException("sqltask_title_required");
            job.setTitle(title.length() > 140 ? title.substring(0, 140) : title);
        }
        if (body.containsKey("queryText") || body.containsKey("query")) {
            Object raw = body.get("queryText") == null ? body.get("query") : body.get("queryText");
            String query = String.valueOf(raw == null ? "" : raw).trim();
            if (query.isEmpty()) throw new IllegalArgumentException("sqltask_query_empty");
            validateReadOnly(query); // fail fast on obviously invalid input
            job.setQueryText(query);
        }
        if (job.getQueryText() == null || job.getQueryText().isBlank()) {
            throw new IllegalArgumentException("sqltask_query_required");
        }
        if (body.containsKey("xp")) job.setXpReward((int) Math.max(0, parse(body.get("xp"), job.getXpReward())));
        if (body.containsKey("rp")) job.setRpReward((int) Math.max(0, parse(body.get("rp"), job.getRpReward())));
        if (body.containsKey("interval_minutes")) {
            job.setIntervalMinutes((int) Math.max(MIN_INTERVAL_MINUTES, parse(body.get("interval_minutes"), job.getIntervalMinutes())));
        }
        if (body.containsKey("enabled")) job.setEnabled(Boolean.parseBoolean(String.valueOf(body.get("enabled"))));
        if (job.getTitle() == null || job.getTitle().isBlank()) throw new IllegalArgumentException("sqltask_title_required");
    }

    private static long parse(Object value, long fallback) {
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private Map<String, Object> view(SqlTaskJob job) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", job.getExternalId());
        row.put("database_id", job.getId());
        row.put("title", job.getTitle());
        row.put("query", job.getQueryText());
        row.put("xp", job.getXpReward());
        row.put("rp", job.getRpReward());
        row.put("interval_minutes", job.getIntervalMinutes());
        row.put("enabled", job.isEnabled());
        row.put("last_run_at", job.getLastRunAt() == null ? null : job.getLastRunAt().toString());
        row.put("last_status", job.getLastStatus());
        row.put("last_message", job.getLastMessage());
        row.put("last_rows", job.getLastRows());
        row.put("last_granted", job.getLastGranted());
        row.put("run_count", job.getRunCount());
        row.put("created_at", job.getCreatedAt() == null ? null : job.getCreatedAt().toString());
        return row;
    }
}
