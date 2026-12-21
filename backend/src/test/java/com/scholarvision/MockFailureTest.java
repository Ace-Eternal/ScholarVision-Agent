package com.scholarvision;

import com.scholarvision.client.ModelCalls;
import com.scholarvision.client.mock.MockScenario;
import com.scholarvision.client.mock.MockAsrClient;
import com.scholarvision.client.mock.MockLlmClient;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.media.AudioExtractor;
import com.scholarvision.media.PdfTextExtractor;
import com.scholarvision.service.ReportService;
import com.scholarvision.service.MaterialParser;
import org.junit.jupiter.api.AfterEach;
import com.scholarvision.service.ReportTimings;
import com.scholarvision.storage.FileStorageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import static org.assertj.core.api.Assertions.*;

class MockFailureTest {
    private MaterialParser parser;

    @AfterEach
    void close() {
        parser.close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void abortsAndCleansUp(boolean failAsr, @TempDir Path dir) throws Exception {
        var calls = new ModelCalls();
        var timings = new ReportTimings();
        parser = new MaterialParser(new AudioExtractor(new ObjectMapper()), new PdfTextExtractor(),
                new MockAsrClient(calls, failAsr, MockScenario.NORMAL, 0), 120000, 180000);
        var service = new ReportService(null, new FileStorageService(dir.toString()), parser,
                new MockLlmClient(calls, !failAsr, 0, MockScenario.NORMAL), calls, timings, null);
        Path samples = Path.of("../fixtures/v0.1");
        var video = new MockMultipartFile("video", "report.mp4", "video/mp4",
                Files.readAllBytes(samples.resolve("report.mp4")));
        var paper = new MockMultipartFile("paper", "paper.pdf", "application/pdf",
                Files.readAllBytes(samples.resolve("paper-v1.pdf")));
        assertThatThrownBy(() -> service.createReport(video, paper, "视频与论文是否一致？", 1L))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(failAsr ? "ASR_FAILED" : "LLM_FAILED");
        assertThat(calls.snapshot()).isEqualTo(new ModelCalls.Counts(1, failAsr ? 0 : 1));
        var stages = timings.snapshot();
        assertThat(stages.get("serviceMs")).isGreaterThanOrEqualTo(stages.get("asrMs"));
        assertThat(stages.get("dbInsertMs")).isNull();
        if (failAsr) {
            assertThat(stages.get("pdfExtractMs")).isNotNegative();
            assertThat(stages.get("llmMs")).isNull();
        } else {
            assertThat(stages.get("llmMs")).isNotNegative();
        }
        try (var files = Files.walk(dir)) {
            assertThat(files.filter(Files::isRegularFile)).isEmpty();
        }
    }
}
