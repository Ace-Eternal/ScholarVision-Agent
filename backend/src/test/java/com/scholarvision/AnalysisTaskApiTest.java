package com.scholarvision;

import com.fasterxml.jackson.databind.JsonNode;
import com.scholarvision.client.AsrClient;
import com.scholarvision.client.LlmClient;
import com.scholarvision.media.PdfTextExtractor;
import com.scholarvision.service.AnalysisTaskService;
import com.scholarvision.service.AnalysisMessage;
import com.scholarvision.service.MaterialParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
    @MockitoSpyBean AsrClient asr;
    @MockitoSpyBean PdfTextExtractor pdf;
    @Autowired MaterialParser parser;
    @Autowired AnalysisTaskService tasks;
    private String auth;
    private long user;
    private byte[] payload;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry properties) {
        properties.add("scholarvision.mq.consume", () -> true);
        properties.add("scholarvision.mq.topic", () -> System.getProperty("sv.test.topic", "analysis-test"));
        properties.add("scholarvision.mq.group", () -> System.getProperty("sv.test.topic", "analysis-test") + "-worker");
        properties.add("scholarvision.analysis.asr-timeout-ms", () -> 1000);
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
    void bothBranchesEnterBeforeEitherMayReturn() throws Exception {
        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        var paperDone = new CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
            Object text = call.callRealMethod();
            paperDone.countDown();
            return text;
        }).when(pdf).extract(any());
        doAnswer(call -> {
            entered.countDown();
            assertThat(release.await(15, TimeUnit.SECONDS)).isTrue();
            return call.callRealMethod();
        }).when(asr).transcribe(any());
        when(llm.generate(anyString())).thenReturn("汇合成功");
        String id = accepted();
        try {
            assertThat(paperDone.await(12, TimeUnit.SECONDS)).isTrue();
            assertThat(task(id).required("status").asText()).isEqualTo("RUNNING");
            verifyNoInteractions(llm);
        } finally {
            release.countDown();
        }
        finished(id, "SUCCEEDED");
        verify(llm).generate(anyString());
    }

    private void failedWithoutReport(String id, String reason) {
        var result = finished(id, "FAILED");
        assertThat(result.required("errorMessage").asText()).contains(reason);
        assertThat(result.path("reportId").asText("")).isEmpty();
        verifyNoInteractions(llm);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM reports WHERE user_id=?", Integer.class, user)).isZero();
        System.out.println("FAULT " + reason + " FAILED reports=0 llm=0");
    }

    @Test
    void corruptPdfNeverGenerates() throws Exception {
        Path broken = Files.writeString(root.resolve("broken.pdf"), "%PDF-1.7 invalid");
        doAnswer(call -> new PdfTextExtractor().extract(broken)).when(pdf).extract(any());
        failedWithoutReport(accepted(), "PDF 损坏");
    }

    @Test
    void timeoutWaitsForReaderBeforeCleanup() throws Exception {
        var interrupted = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var wav = new AtomicReference<Path>();
        doAnswer(call -> {
            wav.set(call.getArgument(0));
            try {
                release.await(15, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                interrupted.countDown();
                release.await(10, TimeUnit.SECONDS);
            }
            return "迟到的转写";
        }).when(asr).transcribe(any());
        try {
            String id = accepted();
            assertThat(interrupted.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(wav.get()).exists();
            assertThat(task(id).required("status").asText()).isEqualTo("RUNNING");
            release.countDown();
            failedWithoutReport(id, "语音识别超时");
            assertThat(wav.get()).doesNotExist();
        } finally {
            release.countDown();
        }
    }

    @Test
    void rejectsSecondBranchAndDrainsFirst() throws Exception {
        var pool = (ThreadPoolExecutor) ReflectionTestUtils.getField(parser, "pool");
        var release = new CountDownLatch(1);
        var busy = new CountDownLatch(4);
        try {
            for (int i = 0; i < 4; i++) pool.execute(() -> {
                busy.countDown();
                try {
                    release.await(15, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
            assertThat(busy.await(5, TimeUnit.SECONDS)).isTrue();
            for (int i = 0; i < 3; i++) pool.execute(() -> {});
            String id = accepted();
            failedWithoutReport(id, "解析队列已满");
            assertThat(pool.getQueue().remainingCapacity()).isZero();
            release.countDown();
            await().atMost(Duration.ofSeconds(5)).until(() -> pool.getQueue().isEmpty() && pool.getActiveCount() == 0);
            verify(asr, never()).transcribe(any());
        } finally {
            release.countDown();
        }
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
    void brokerAcceptsSixWhileBothConsumersAreBusy() throws Exception {
        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        when(llm.generate(anyString())).thenAnswer(call -> {
            entered.countDown();
            if (!release.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("等待释放超时");
            return "模拟分析结果";
        });
        var ids = new ArrayList<String>();
        try {
            for (int i = 0; i < 6; i++) ids.add(accepted());
            assertThat(entered.await(15, TimeUnit.SECONDS)).isTrue();
            assertThat(db.queryForList("SELECT status FROM analysis_tasks WHERE user_id=? ORDER BY id",
                    String.class, user)).containsExactlyInAnyOrder("RUNNING", "RUNNING", "QUEUED", "QUEUED", "QUEUED", "QUEUED");
        } finally {
            release.countDown();
        }
        for (String id : ids) finished(id, "SUCCEEDED");
        verify(llm, times(6)).generate(anyString());
        assertThat(tasks.consume(message(Long.parseLong(ids.getFirst())))).isTrue();
        verify(llm, times(6)).generate(anyString());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM reports WHERE user_id=?", Integer.class, user)).isEqualTo(6);
    }

    private AnalysisMessage message(long id) throws Exception {
        var data = json.readTree(payload);
        return AnalysisMessage.of(id, user, data.required("videoId").asLong(), data.required("paperId").asLong());
    }

    private long queued() throws Exception {
        var input = json.readTree(payload);
        db.update("""
                INSERT INTO analysis_tasks(user_id, video_id, paper_id, question, status)
                VALUES (?, ?, ?, ?, 'QUEUED')
                """, user, input.get("videoId").asLong(), input.get("paperId").asLong(),
                input.get("question").textValue());
        return db.queryForObject("SELECT id FROM analysis_tasks WHERE user_id=?", Long.class, user);
    }

    @Test
    void validatesWireMessageAndMissingMaterial() throws Exception {
        long id = queued();
        var original = message(id);
        var bytes = json.writeValueAsBytes(original);
        assertThat(json.readTree(bytes).required("taskId").isTextual()).isTrue();
        assertThat(json.readValue(bytes, AnalysisMessage.class)).isEqualTo(original);
        assertThat(tasks.consume(json.readValue("{}", AnalysisMessage.class))).isFalse();
        assertThat(tasks.consume(new AnalysisMessage("-1", original.userId(), original.videoId(),
                original.paperId(), original.target()))).isFalse();
        assertThat(tasks.consume(new AnalysisMessage(original.taskId(), "0", original.videoId(),
                original.paperId(), original.target()))).isFalse();
        assertThat(tasks.consume(new AnalysisMessage(original.taskId(), original.userId(), original.videoId(),
                original.paperId(), "UNKNOWN"))).isFalse();
        assertThat(task(original.taskId()).required("status").asText()).isEqualTo("QUEUED");
        db.update("UPDATE videos SET deleted_at=NOW() WHERE id=?", original.videoId());
        assertThat(tasks.consume(original)).isFalse();
        failedWithoutReport(original.taskId(), "未找到指定资料");
        verifyNoInteractions(asr);
    }

    @Test
    void concurrentDeliveryHasOneOwner() throws Exception {
        var input = message(queued());
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(llm.generate(anyString())).thenAnswer(call -> {
            entered.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("等待释放超时");
            return "分析完成";
        });
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var results = new java.util.concurrent.ExecutorCompletionService<Boolean>(workers);
            results.submit(() -> tasks.consume(input));
            results.submit(() -> tasks.consume(input));
            try {
                assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(results.poll(5, TimeUnit.SECONDS).get()).isFalse();
            } finally {
                release.countDown();
            }
            assertThat(results.take().get()).isTrue();
        }
        assertThat(tasks.consume(input)).isTrue();
        verify(llm).generate(anyString());
        verify(asr).transcribe(any());
    }

    @Test
    void lostExecutionClaimRollsBackReportAndCannotRunTwice() throws Exception {
        long id = queued();
        when(llm.generate(anyString())).thenAnswer(call -> {
            db.update("UPDATE analysis_tasks SET status='FAILED', error_message='已终止' WHERE id=?", id);
            return "模拟分析结果";
        });
        assertThat(tasks.consume(message(id))).isFalse();
        assertThat(tasks.consume(message(id))).isFalse();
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
