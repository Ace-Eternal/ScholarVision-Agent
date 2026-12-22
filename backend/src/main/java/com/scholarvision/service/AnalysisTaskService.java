package com.scholarvision.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scholarvision.client.ModelCalls;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.service.MaterialService.Kind;
import java.sql.Statement;
import org.apache.rocketmq.client.exception.MQBrokerException;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.apache.rocketmq.remoting.exception.RemotingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;
import static org.springframework.http.HttpStatus.*;

@Service
public class AnalysisTaskService {
    public record Receipt(String taskId) {}
    public record State(String taskId, String status, String reportId, String errorMessage) {}
    private record Task(AnalysisMessage message, String question, String status) {}

    private static final Logger LOG = LoggerFactory.getLogger(AnalysisTaskService.class);
    private final DefaultMQProducer producer;
    private final ObjectMapper json;
    private final String topic;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final MaterialService materials;
    private final ReportService reports;

    public AnalysisTaskService(JdbcTemplate jdbc, TransactionTemplate transactions,
                               MaterialService materials, ReportService reports, DefaultMQProducer producer,
                               ObjectMapper json, @Value("${scholarvision.mq.topic:analysis-task}") String topic) {
        this.producer = producer;
        this.json = json;
        this.topic = topic;
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.materials = materials;
        this.reports = reports;
    }

    public Receipt submit(long user, long video, long paper, String question) {
        String normalized = reports.prepare(question, user).question;
        materials.owned(Kind.VIDEO, user, video);
        materials.owned(Kind.PAPER, user, paper);
        long id = transactions.execute(status -> register(user, video, paper, normalized));
        var task = AnalysisMessage.of(id, user, video, paper);
        byte[] body;
        try {
            body = json.writeValueAsBytes(task);
        } catch (JsonProcessingException ex) {
            String reason = "任务未发送，请稍后重新提交。";
            jdbc.update("""
                    UPDATE analysis_tasks SET status='REJECTED', error_message=?, finished_at=NOW(6)
                    WHERE id=? AND status='QUEUED'
                    """, reason, id);
            throw new BusinessException(SERVICE_UNAVAILABLE, "ANALYSIS_NOT_SENT", reason);
        }
        try {
            var result = producer.send(new Message(topic, null, task.taskId(), body));
            LOG.info("分析任务 {} 发送状态 {} 消息 {}", id, result.getSendStatus(), result.getMsgId());
            if (result.getSendStatus() == SendStatus.SEND_OK) return new Receipt(task.taskId());
        } catch (MQClientException | MQBrokerException | RemotingException | InterruptedException ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            LOG.warn("分析任务 {} 投递结果未知", id, ex);
        }
        throw new BusinessException(SERVICE_UNAVAILABLE, "ANALYSIS_SEND_UNKNOWN",
                "任务 #" + id + " 已登记，暂时无法确认投递结果。请稍后查看历史报告，避免重复提交。");
    }

    private long register(long user, long video, long paper, String question) {
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO analysis_tasks(user_id, video_id, paper_id, question, status)
                    VALUES (?, ?, ?, ?, 'QUEUED')
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, user);
            statement.setLong(2, video);
            statement.setLong(3, paper);
            statement.setString(4, question);
            return statement;
        }, key);
        return key.getKey().longValue();
    }

    public boolean consume(AnalysisMessage message) {
        if (message == null || message.taskId() == null || !message.taskId().matches("[1-9][0-9]{0,18}")) return false;
        long id = Long.parseLong(message.taskId());
        var task = jdbc.queryForObject("""
                SELECT user_id, video_id, paper_id, question, status FROM analysis_tasks WHERE id=?
                """, (rs, row) -> new Task(AnalysisMessage.of(id, rs.getLong(1), rs.getLong(2), rs.getLong(3)),
                        rs.getString(4), rs.getString(5)), id);
        if (!message.equals(task.message())) return false;
        if (!"QUEUED".equals(task.status())) return "SUCCEEDED".equals(task.status());
        long user = Long.parseLong(message.userId());
        if (jdbc.update("""
                UPDATE analysis_tasks SET status='RUNNING', started_at=NOW(6)
                WHERE id=? AND status='QUEUED'
                """, id) != 1) {
            return "SUCCEEDED".equals(get(user, id).status());
        }
        try {
            ModelCalls.inTask(() -> reports.fromMaterials(Long.parseLong(message.videoId()),
                    Long.parseLong(message.paperId()), task.question(), user, new ReportTimings(), id));
            return true;
        } catch (RuntimeException ex) {
            // 提交结果未知时保留状态，等待重新投递后再判断。
            if (ex instanceof TransactionException && !(ex instanceof UnexpectedRollbackException)) throw ex;
            LOG.warn("分析任务 {} 失败", id, ex);
            String reason = ex instanceof BusinessException ? ex.getMessage() : "分析失败，请稍后重试";
            jdbc.update("""
                    UPDATE analysis_tasks SET status='FAILED', error_message=?, finished_at=NOW(6)
                    WHERE id=? AND status='RUNNING'
                    """, reason, id);
            return false;
        }
    }

    public State get(long user, long id) {
        return jdbc.query("""
                SELECT id, status, report_id, error_message FROM analysis_tasks WHERE id=? AND user_id=?
                """, (rs, row) -> new State(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)),
                id, user).stream().findFirst().orElseThrow(() ->
                        new BusinessException(NOT_FOUND, "TASK_NOT_FOUND", "未找到指定分析任务"));
    }
}
