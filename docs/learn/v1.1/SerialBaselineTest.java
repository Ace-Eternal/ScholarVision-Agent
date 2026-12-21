package com.scholarvision;

import com.scholarvision.client.AsrClient;
import com.scholarvision.client.LlmClient;
import com.scholarvision.media.AudioExtractor;
import com.scholarvision.media.PdfTextExtractor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 2026-12-21 Codex。仅在 V1.0 隔离副本运行，按串行工作线程关联同一任务的事件。
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SerialBaselineTest extends AuthenticatedMvcTestBase {
    @MockitoSpyBean AudioExtractor audio;
    @MockitoBean AsrClient asr;
    @MockitoSpyBean PdfTextExtractor pdf;
    @MockitoBean LlmClient llm;
    private String auth;
    private volatile long start;
    private final Map<String, String> events = new ConcurrentHashMap<>();
    private final ThreadLocal<StringBuilder> trace = new ThreadLocal<>();

    private String upload(String kind, String name, String type) throws Exception {
        var file = new MockMultipartFile("file", name, type, Files.readAllBytes(Path.of("../fixtures/v0.1", name)));
        return response(mvc.perform(multipart("/api/" + kind).file(file).header("Authorization", auth))
                .andExpect(status().isCreated())).required("id").textValue();
    }

    private long ms() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private String stage(String name, int seconds) throws InterruptedException {
        trace.get().append(" ").append(name).append("=").append(ms());
        TimeUnit.SECONDS.sleep(seconds);
        trace.get().append("-").append(ms());
        return name;
    }

    @Test
    void baseline() throws Exception {
        auth = registerAndLogin(username);
        String video = upload("videos", "report.mp4", "video/mp4");
        String paper = upload("papers", "paper-v1.pdf", "application/pdf");
        doReturn(1.0).when(audio).extract(any(), any());
        when(asr.transcribe(any())).thenAnswer(call -> {
            trace.set(new StringBuilder(Thread.currentThread().getName()));
            return stage("asr", 3);
        });
        doAnswer(call -> stage("pdf", 2)).when(pdf).extract(any());
        when(llm.generate(anyString())).thenAnswer(call -> {
            String question = call.<String>getArgument(0).lines().reduce((a, b) -> b).orElseThrow();
            String result = stage("llm", 1);
            events.put(question, trace.get().toString());
            trace.remove();
            return result;
        });
        clearInvocations(asr, pdf, llm);
        for (int n : new int[]{1, 4}) {
            var gate = new CyclicBarrier(n + 1);
            try (var pool = Executors.newFixedThreadPool(n)) {
                for (int i = 0; i < n; i++) {
                    String q = "run-" + n + "-" + i;
                    byte[] body = json.writeValueAsBytes(Map.of("videoId", video, "paperId", paper, "question", q));
                    pool.submit(() -> {
                        gate.await(10, TimeUnit.SECONDS);
                        long sent = ms();
                        String id = response(mvc.perform(post("/api/analysis-tasks").header("Authorization", auth)
                                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isAccepted()))
                                .required("taskId").asText();
                        System.out.printf("BASE %s id=%s submit=%d accepted=%d%n", q, id, sent, ms());
                        return id;
                    });
                }
                long epoch = db.queryForObject("SELECT UNIX_TIMESTAMP(NOW(6))*1000 DIV 1", Long.class);
                start = System.nanoTime();
                gate.await(10, TimeUnit.SECONDS);
                String pattern = "run-" + n + "-%";
                await().atMost(Duration.ofSeconds(30)).until(() -> db.queryForObject(
                        "SELECT COUNT(*) FROM analysis_tasks WHERE question LIKE ? AND status='SUCCEEDED'",
                        Integer.class, pattern) == n);
                for (var row : db.queryForList("""
                        SELECT question,id,report_id,UNIX_TIMESTAMP(finished_at)*1000 DIV 1 - ? AS done
                        FROM analysis_tasks WHERE question LIKE ? ORDER BY id
                        """, epoch, pattern)) {
                    assertThat(row.get("report_id")).isNotNull();
                    assertThat(events).containsKey((String) row.get("question"));
                    System.out.println("BASE " + row + " " + events.get(row.get("question")));
                }
                verify(asr, times(n)).transcribe(any());
                verify(pdf, times(n)).extract(any());
                verify(llm, times(n)).generate(anyString());
                System.out.printf("BASE n=%d asr=%d pdf=%d llm=%d%n", n, n, n, n);
                clearInvocations(asr, pdf, llm);
            }
        }
    }
}
