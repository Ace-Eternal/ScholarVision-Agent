package com.scholarvision;

import com.scholarvision.client.AsrClient;
import com.scholarvision.client.LlmClient;
import com.scholarvision.media.AudioExtractor;
import com.scholarvision.media.PdfTextExtractor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import com.scholarvision.service.AnalysisTaskService;
import org.springframework.context.ApplicationContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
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

// 2026-12-21 Codex。仅在 V1.0 / V1.1 隔离副本运行，按任务工作目录关联同一任务的事件。
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ParallelBaselineTest extends AuthenticatedMvcTestBase {
    @MockitoSpyBean AudioExtractor audio;
    @MockitoBean AsrClient asr;
    @MockitoSpyBean PdfTextExtractor pdf;
    @MockitoBean LlmClient llm;
    private String auth;
    private volatile long start;
    private final Map<String, String> events = new ConcurrentHashMap<>();
    @Autowired AnalysisTaskService tasks;
    @Autowired ApplicationContext context;
    private record Span(long begin, long end, String worker) {}
    private final Map<String, Span> spans = new ConcurrentHashMap<>();
    private final AtomicInteger peak = new AtomicInteger();

    private String upload(String kind, String name, String type) throws Exception {
        var file = new MockMultipartFile("file", name, type, Files.readAllBytes(Path.of("../fixtures/v0.1", name)));
        return response(mvc.perform(multipart("/api/" + kind).file(file).header("Authorization", auth))
                .andExpect(status().isCreated())).required("id").textValue();
    }

    private long ms() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private String stage(String name, String token, int seconds) throws InterruptedException {
        long begin = ms();
        var control = (ThreadPoolExecutor) ReflectionTestUtils.getField(tasks, "pool");
        int parsing = context.containsBean("materialParser")
                ? ((ThreadPoolExecutor) ReflectionTestUtils.getField(context.getBean("materialParser"), "pool")).getActiveCount()
                : 0;
        peak.accumulateAndGet(control.getActiveCount() + parsing, Math::max);
        TimeUnit.SECONDS.sleep(seconds);
        var span = new Span(begin, ms(), Thread.currentThread().getName());
        assertThat(spans.putIfAbsent(name + token, span)).isNull();
        return name + token;
    }

    private String token(Path file) {
        return file.getParent().getFileName().toString();
    }

    @Test
    void baseline() throws Exception {
        auth = registerAndLogin(username);
        String video = upload("videos", "report.mp4", "video/mp4");
        String paper = upload("papers", "paper-v1.pdf", "application/pdf");
        doReturn(1.0).when(audio).extract(any(), any());
        when(asr.transcribe(any())).thenAnswer(call -> stage("asr", token(call.getArgument(0)), 3));
        doAnswer(call -> stage("pdf", token(call.getArgument(0)), 2)).when(pdf).extract(any());
        when(llm.generate(anyString())).thenAnswer(call -> {
            String prompt = call.getArgument(0);
            String question = prompt.lines().reduce((a, b) -> b).orElseThrow();
            String key = prompt.lines().filter(line -> line.startsWith("asranalysis-")).findFirst().orElseThrow();
            String token = key.substring(3);
            assertThat(prompt).contains("pdf" + token);
            Span a = spans.get(key);
            Span p = spans.get("pdf" + token);
            long overlap = Math.min(a.end, p.end) - Math.max(a.begin, p.begin);
            if (context.containsBean("materialParser")) assertThat(overlap).isPositive();
            else assertThat(overlap).isNotPositive();
            String result = stage("llm", token, 1);
            events.put(question, "asr=" + a + " pdf=" + p + " llm=" + spans.get(result) + " overlap=" + Math.max(0, overlap));
            return result;
        });
        clearInvocations(asr, pdf, llm);
        for (int n : new int[]{1, 4}) {
            var durations = new ArrayList<Long>();
            for (int round = 1; round <= 3; round++) {
                peak.set(0);
                String prefix = "run-" + n + "-" + round + "-";
                long done = 0;
                var submissions = new ArrayList<Future<String>>();
                var gate = new CyclicBarrier(n + 1);
                try (var pool = Executors.newFixedThreadPool(n)) {
                    for (int i = 0; i < n; i++) {
                        String q = prefix + i;
                        byte[] body = json.writeValueAsBytes(Map.of("videoId", video, "paperId", paper, "question", q));
                        submissions.add(pool.submit(() -> {
                            gate.await(10, TimeUnit.SECONDS);
                            long sent = ms();
                            String id = response(mvc.perform(post("/api/analysis-tasks").header("Authorization", auth)
                                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isAccepted()))
                                    .required("taskId").asText();
                            System.out.printf("BASE %s id=%s submit=%d accepted=%d%n", q, id, sent, ms());
                            return id;
                        }));
                    }
                    long epoch = db.queryForObject("SELECT UNIX_TIMESTAMP(NOW(6))*1000 DIV 1", Long.class);
                    start = System.nanoTime();
                    gate.await(10, TimeUnit.SECONDS);
                    for (var submission : submissions) submission.get(10, TimeUnit.SECONDS);
                    String pattern = prefix + "%";
                    await().atMost(Duration.ofSeconds(30)).until(() -> db.queryForObject(
                            "SELECT COUNT(*) FROM analysis_tasks WHERE question LIKE ? AND status='SUCCEEDED'",
                            Integer.class, pattern) == n);
                    for (var row : db.queryForList("""
                            SELECT question,id,report_id,UNIX_TIMESTAMP(finished_at)*1000 DIV 1 - ? AS done
                            FROM analysis_tasks WHERE question LIKE ? ORDER BY id
                            """, epoch, pattern)) {
                        assertThat(row.get("report_id")).isNotNull();
                        assertThat(events).containsKey((String) row.get("question"));
                        done = Math.max(done, ((Number) row.get("done")).longValue());
                        System.out.println("BASE " + row + " " + events.get(row.get("question")));
                    }
                    verify(asr, times(n)).transcribe(any());
                    verify(pdf, times(n)).extract(any());
                    verify(llm, times(n)).generate(anyString());
                    System.out.printf("BASE n=%d asr=%d pdf=%d llm=%d%n", n, n, n, n);
                    clearInvocations(asr, pdf, llm);
                    durations.add(done);
                    System.out.printf("BASE %s done=%d rejected=0 peak=%d%n", prefix, done, peak.get());
                }
            }
            Collections.sort(durations);
            long median = durations.get(1);
            System.out.printf("BASE n=%d median=%d rate=%.2f/min%n", n, median, 60000.0 * n / median);
        }
    }
}
