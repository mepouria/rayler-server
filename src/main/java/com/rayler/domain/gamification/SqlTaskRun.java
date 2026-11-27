package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/** Run history of an owner-defined SQL task job. */
@Entity
@Table(name = "sql_task_runs", indexes = {
        @Index(name = "idx_sql_task_runs_job", columnList = "job_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class SqlTaskRun extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "sql_task_runs_seq")
    @SequenceGenerator(name = "sql_task_runs_seq", sequenceName = "sql_task_runs_seq", allocationSize = 50)
    private Long id;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    /** ok | error */
    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "rows_found", nullable = false)
    @Builder.Default
    private long rowsFound = 0;

    @Column(name = "users_granted", nullable = false)
    @Builder.Default
    private long usersGranted = 0;

    @Column(name = "duration_ms", nullable = false)
    @Builder.Default
    private long durationMs = 0;

    @Column(length = 500)
    private String message;

    @Column(name = "sample_rows", columnDefinition = "TEXT")
    private String sampleRows;
}
