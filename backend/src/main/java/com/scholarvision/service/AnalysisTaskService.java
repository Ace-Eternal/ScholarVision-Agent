package com.scholarvision.service;

import com.scholarvision.client.ModelCalls;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.service.MaterialService.Kind;
import jakarta.annotation.PreDestroy;
import java.sql.Statement;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import static org.springframework.http.HttpStatus.*;

@Service
public class AnalysisTaskService {
    public record Receipt(String taskId) {}
    public record State(String taskId, String status, String reportId, String errorMessage) {}
    private record Input(long user, long video, long paper, String question) {}

    private static final Logger LOG = LoggerFactory.getLogger(AnalysisTaskService.class);
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(3), Thread.ofPlatform().name("analysis-", 1).factory(),
            new ThreadPoolExecutor.AbortPolicy());
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final MaterialService materials;
    private final ReportService reports;

    public AnalysisTaskService(JdbcTemplate jdbc, TransactionTemplate transactions,
                               MaterialService materials, ReportService reports) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.materials = materials;
        this.reports = reports;
    }

    public Receipt submit(long user, long video, long paper, String question) {
        String normalized = reports.prepare(question, user).question;
        materials.owned(Kind.VIDEO, user, video);
        materials.owned(Kind.PAPER, user, paper);
        // 先完成登记事务，再交给其他线程。队列中只保留任务主键。
        long id = transactions.execute(status -> register(new Input(user, video, paper, normalized)));
        try {
            pool.execute(() -> run(id));
        } catch (RejectedExecutionException full) {
            String reason = "系统繁忙，请稍后重试";
            jdbc.update("""
                    UPDATE analysis_tasks SET status='REJECTED', error_message=?, finished_at=NOW(6)
                    WHERE id=? AND status='QUEUED'
                    """, reason, id);
            throw new BusinessException(SERVICE_UNAVAILABLE, "ANALYSIS_BUSY", reason);
        }
        return new Receipt(Long.toString(id));
    }

    private long register(Input input) {
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO analysis_tasks(user_id, video_id, paper_id, question, status)
                    VALUES (?, ?, ?, ?, 'QUEUED')
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, input.user());
            statement.setLong(2, input.video());
            statement.setLong(3, input.paper());
            statement.setString(4, input.question());
            return statement;
        }, key);
        return key.getKey().longValue();
    }

    void run(long id) {
        if (jdbc.update("""
                UPDATE analysis_tasks SET status='RUNNING', started_at=NOW(6)
                WHERE id=? AND status='QUEUED'
                """, id) != 1) return;
        try {
            var input = jdbc.queryForObject("""
                    SELECT user_id, video_id, paper_id, question FROM analysis_tasks WHERE id=?
                    """, (rs, row) -> new Input(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4)), id);
            ModelCalls.inTask(() -> reports.fromMaterials(input.video(), input.paper(), input.question(),
                    input.user(), new ReportTimings(), id));
        } catch (RuntimeException ex) {
            LOG.warn("分析任务 {} 失败", id, ex);
            String reason = ex instanceof BusinessException ? ex.getMessage() : "分析失败，请稍后重试";
            jdbc.update("""
                    UPDATE analysis_tasks SET status='FAILED', error_message=?, finished_at=NOW(6)
                    WHERE id=? AND status='RUNNING'
                    """, reason, id);
        }
    }

    public State get(long user, long id) {
        return jdbc.query("""
                SELECT id, status, report_id, error_message FROM analysis_tasks WHERE id=? AND user_id=?
                """, (rs, row) -> new State(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)),
                id, user).stream().findFirst().orElseThrow(() ->
                        new BusinessException(NOT_FOUND, "TASK_NOT_FOUND", "未找到指定分析任务"));
    }

    @PreDestroy
    void close() {
        pool.close();
    }
}
