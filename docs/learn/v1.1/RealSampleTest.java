package com.scholarvision;

import com.scholarvision.client.mock.MockAsrClient;
import com.scholarvision.client.mock.MockLlmClient;
import com.scholarvision.media.AudioExtractor;
import com.scholarvision.media.PdfTextExtractor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// 2026-12-21 Codex。计时只包围原方法，不替换音频提取、PDFBox 或本地模型实现。
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RealSampleTest extends AuthenticatedMvcTestBase {
    @MockitoSpyBean AudioExtractor audio;
    @MockitoSpyBean PdfTextExtractor pdf;
    @MockitoSpyBean MockAsrClient asr;
    @MockitoSpyBean MockLlmClient llm;
    private String auth;
    private volatile long start;

    private String upload(String kind, String name, String type) throws Exception {
        var file = new MockMultipartFile("file", name, type, Files.readAllBytes(Path.of("../fixtures/v0.1", name)));
        return response(mvc.perform(multipart("/api/" + kind).file(file).header("Authorization", auth))
                .andExpect(status().isCreated())).required("id").textValue();
    }

    private Answer<Object> timed(String stage) {
        return call -> {
            long begin = System.nanoTime();
            Object output = call.callRealMethod();
            long end = System.nanoTime();
            System.out.printf(Locale.ROOT, "REAL %s %s start=%.3f end=%.3f elapsed=%.3f ms%n",
                    stage, Thread.currentThread().getName(), (begin - start) / 1e6, (end - start) / 1e6,
                    (end - begin) / 1e6);
            return output;
        };
    }

    @Test
    void smallSample() throws Exception {
        auth = registerAndLogin(username);
        byte[] data = json.writeValueAsBytes(Map.of("videoId", upload("videos", "report.mp4", "video/mp4"),
                "paperId", upload("papers", "paper-v1.pdf", "application/pdf"), "question", "基线提高了多少个百分点？"));
        clearInvocations(audio, pdf, asr, llm);
        doAnswer(timed("ffprobe+ffmpeg")).when(audio).extract(any(), any());
        doAnswer(timed("pdf")).when(pdf).extract(any());
        doAnswer(timed("mockAsr")).when(asr).transcribe(any());
        doAnswer(timed("mockLlm")).when(llm).generate(anyString());
        long epoch = db.queryForObject("SELECT UNIX_TIMESTAMP(NOW(6))*1000 DIV 1", Long.class);
        start = System.nanoTime();
        String id = response(mvc.perform(post("/api/analysis-tasks").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(data)).andExpect(status().isAccepted()))
                .required("taskId").asText();
        double accepted = (System.nanoTime() - start) / 1e6;
        var task = await().atMost(Duration.ofSeconds(30)).until(() -> response(mvc.perform(
                get("/api/analysis-tasks/" + id).header("Authorization", auth)).andExpect(status().isOk())),
                row -> row.path("status").asText().equals("SUCCEEDED"));
        String report = task.required("reportId").asText();
        assertThat(report).isNotBlank();
        mvc.perform(get("/api/reports/" + report).header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.answer").isNotEmpty());
        long done = db.queryForObject("SELECT UNIX_TIMESTAMP(finished_at)*1000 DIV 1 - ? FROM analysis_tasks WHERE id=?",
                Long.class, epoch, id);
        verify(audio).extract(any(), any());
        verify(pdf).extract(any());
        verify(asr).transcribe(any());
        verify(llm).generate(anyString());
        System.out.printf(Locale.ROOT, "REAL id=%s report=%s SUCCEEDED accepted=%.3f done=%d ms audio=1 pdf=1 asr=1 llm=1%n",
                id, report, accepted, done);
    }
}
