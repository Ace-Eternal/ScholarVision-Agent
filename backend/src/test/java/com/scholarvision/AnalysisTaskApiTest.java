package com.scholarvision;

import com.fasterxml.jackson.databind.JsonNode;
import com.scholarvision.client.LlmClient;
import com.scholarvision.service.AnalysisTaskService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 后台线程必须能读到已提交的资料和任务，不能由测试事务包住请求。
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AnalysisTaskApiTest extends AuthenticatedMvcTestBase {
    private static final String API = "/api/analysis-tasks";
    @TempDir static Path root;
    @MockitoBean LlmClient llm;
    @Autowired AnalysisTaskService tasks;
    private String auth;
    private long user;
    private byte[] payload;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry properties) {
        properties.add("scholarvision.storage", root::toString);
        // 默认使用临时目录，复测时显式指定隔离的 MinIO 桶。
        properties.add("scholarvision.backend", () -> System.getProperty("sv.test.backend", "local"));
    }

    @BeforeEach
    void prepare() throws Exception {
        auth = registerAndLogin(username);
        user = owner(username);
        payload = json.writeValueAsBytes(Map.of("videoId", upload("videos", "report.mp4", "video/mp4"),
                "paperId", upload("papers", "paper-v1.pdf", "application/pdf"), "question", "基线提高了多少个百分点？"));
    }

    private String upload(String kind, String name, String type) throws Exception {
        var file = new MockMultipartFile("file", name, type, Files.readAllBytes(Path.of("../fixtures/v0.1", name)));
        return response(mvc.perform(multipart("/api/" + kind).file(file).header("Authorization", auth))
                .andExpect(status().isCreated())).required("id").textValue();
    }

    private ResultActions submit(String bearer) throws Exception {
        return mvc.perform(post(API).header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                .content(payload));
    }

    private String accepted() throws Exception {
        return response(submit(auth).andExpect(status().isAccepted()).andExpect(jsonPath("$.taskId").isString()))
                .required("taskId").textValue();
    }

    private JsonNode task(String id) throws Exception {
        return response(mvc.perform(get(API + "/" + id).header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.taskId").value(id)));
    }

    private JsonNode finished(String id, String state) {
        return await().atMost(Duration.ofSeconds(20)).until(() -> task(id),
                result -> state.equals(result.required("status").textValue()));
    }

    @Test
    void acceptsBeforeModelReturnsAndRestrictsOwnership() throws Exception {
        var release = new CountDownLatch(1);
        when(llm.generate(anyString())).thenAnswer(call -> {
            if (!release.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("未提前返回");
            return "模拟分析结果";
        });
        String id;
        try {
            id = accepted();
            finished(id, "RUNNING");
            String other = registerAndLogin("b" + username);
            mvc.perform(get(API + "/" + id).header("Authorization", other)).andExpect(status().isNotFound());
            submit(other).andExpect(status().isNotFound());
        } finally {
            release.countDown();
        }
        String report = finished(id, "SUCCEEDED").required("reportId").textValue();
        mvc.perform(get("/api/reports/" + report).header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.answer").value("模拟分析结果"));
        verify(llm).generate(anyString());
    }

    @Test
    void rejectsSixthWithoutLeavingPhantomQueue() throws Exception {
        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        when(llm.generate(anyString())).thenAnswer(call -> {
            entered.countDown();
            if (!release.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("等待释放超时");
            return "模拟分析结果";
        });
        var ids = new ArrayList<String>();
        try {
            ids.add(accepted());
            ids.add(accepted());
            assertThat(entered.await(15, TimeUnit.SECONDS)).isTrue();
            for (int i = 0; i < 3; i++) ids.add(accepted());
            submit(auth).andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("ANALYSIS_BUSY"));
            assertThat(db.queryForList("SELECT status FROM analysis_tasks WHERE user_id=? ORDER BY id",
                    String.class, user)).containsExactly("RUNNING", "RUNNING", "QUEUED", "QUEUED", "QUEUED", "REJECTED");
        } finally {
            release.countDown();
        }
        for (String id : ids) finished(id, "SUCCEEDED");
        verify(llm, times(5)).generate(anyString());
    }

    @Test
    void lostExecutionClaimRollsBackReportAndCannotRunTwice() throws Exception {
        // 直接调用真实工作方法，模拟完成前另一个执行者已改变状态。
        var input = json.readTree(payload);
        db.update("""
                INSERT INTO analysis_tasks(user_id, video_id, paper_id, question, status)
                VALUES (?, ?, ?, ?, 'QUEUED')
                """, user, input.get("videoId").asLong(), input.get("paperId").asLong(),
                input.get("question").textValue());
        long id = db.queryForObject("SELECT id FROM analysis_tasks WHERE user_id=?", Long.class, user);
        when(llm.generate(anyString())).thenAnswer(call -> {
            db.update("UPDATE analysis_tasks SET status='FAILED', error_message='已终止' WHERE id=?", id);
            return "模拟分析结果";
        });
        ReflectionTestUtils.invokeMethod(tasks, "run", id);
        ReflectionTestUtils.invokeMethod(tasks, "run", id);
        verify(llm).generate(anyString());
        assertThat(task(Long.toString(id)).required("errorMessage").textValue()).isEqualTo("已终止");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM reports WHERE user_id=?", Integer.class, user)).isZero();
    }

    @Test
    void recordsFailureWithoutCreatingReport() throws Exception {
        when(llm.generate(anyString())).thenThrow(new IllegalStateException("模拟模型调用异常"));
        JsonNode result = finished(accepted(), "FAILED");
        assertThat(result.required("errorMessage").textValue()).isNotBlank();
        assertThat(result.path("reportId").asText("")).isEmpty();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM reports WHERE user_id=?", Integer.class, user)).isZero();
    }
}
