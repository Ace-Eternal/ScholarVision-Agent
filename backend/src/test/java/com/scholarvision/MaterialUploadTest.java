package com.scholarvision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scholarvision.client.AsrClient;
import com.scholarvision.client.LlmClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import com.scholarvision.media.PdfTextExtractor;
import com.scholarvision.exception.BusinessException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.sound.sampled.AudioSystem;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/scholarvision_test")
@AutoConfigureMockMvc
class MaterialUploadTest {
    private static final Path SAMPLE = Path.of("../fixtures/v0.1");
    @TempDir static Path root;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoSpyBean AsrClient asr;
    @MockitoSpyBean LlmClient llm;

    @DynamicPropertySource
    static void isolatedStorage(DynamicPropertyRegistry registry) {
        registry.add("scholarvision.storage", () -> root.toString());
    }

    private MockMultipartHttpServletRequestBuilder request(byte[] paper) throws Exception {
        return multipart("/api/reports")
                .file(new MockMultipartFile("video", "report.mp4", "video/mp4",
                        Files.readAllBytes(SAMPLE.resolve("report.mp4"))))
                .file(new MockMultipartFile("paper", "paper.pdf", "application/pdf", paper));
    }

    private JsonNode submit(String filename) throws Exception {
        var result = mvc.perform(request(Files.readAllBytes(SAMPLE.resolve(filename)))
                        .param("question", " 提升多少个百分点？ "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysisMode").value("MOCK"))
                .andExpect(jsonPath("$.calls.asr").value(1))
                .andExpect(jsonPath("$.calls.llm").value(1))
                .andExpect(jsonPath("$.question").value("提升多少个百分点？"))
                .andExpect(jsonPath("$.id").doesNotExist()).andReturn();
        var body = json.readTree(result.getResponse().getContentAsByteArray());
        assertThat(root.resolve(body.get("paperPath").asText())).hasSameBinaryContentAs(SAMPLE.resolve(filename));
        assertThat(root.resolve(body.get("videoPath").asText())).hasSameBinaryContentAs(SAMPLE.resolve("report.mp4"));
        var wav = AudioSystem.getAudioFileFormat(root.resolve(body.get("audioPath").asText()).toFile());
        assertThat(wav.getFormat().getSampleRate()).isEqualTo(16000);
        assertThat(wav.getFormat().getChannels()).isEqualTo(1);
        assertThat(wav.getFormat().getSampleSizeInBits()).isEqualTo(16);
        assertThat(body.get("audioSeconds").asDouble()).isCloseTo(70, within(0.1));
        return body;
    }

    @Test
    void sameNamesDifferentDocuments() throws Exception {
        var first = submit("paper-v1.pdf");
        var second = submit("paper-v2.pdf");
        assertThat(first.get("paperPath")).isNotEqualTo(second.get("paperPath"));
        String original = first.get("paperText").asText();
        assertThat(original).contains("100", "80", "84", "实验结果");
        assertThat(second.get("paperText").asText()).isEqualTo(original.replace("84", "82"));
        String prompt = first.get("prompt").asText();
        assertThat(first.get("transcript").asText()).contains("八十道题", "八十四道题").doesNotContain("松林实验");
        assertThat(prompt).contains(first.get("transcript").asText(), original, "提升多少个百分点？")
                .doesNotContain("4个百分点", "5%");
        assertThat(second.get("prompt").asText()).isEqualTo(prompt.replace("84", "82"));
        verify(llm).generate(prompt);
        verify(llm).generate(second.get("prompt").asText());
        verify(asr, times(2)).transcribe(any());
        verifyNoMoreInteractions(llm, asr);
    }

    @Test
    void historyDoesNotInvokeModels() throws Exception {
        mvc.perform(get("/api/reports")).andExpect(status().isOk());
        verifyNoInteractions(asr, llm);
    }

    @Test
    void rejectsInvalidRequestsAndRemovesPartialFiles() throws Exception {
        long before;
        try (var files = Files.walk(root)) {
            before = files.filter(Files::isRegularFile).count();
        }
        var bad = request(new byte[]{1, 2});
        mvc.perform(bad.param("question", "问题")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PDF_INVALID"))
                .andExpect(jsonPath("$.calls.asr").value(1))
                .andExpect(jsonPath("$.calls.llm").value(0));
        mvc.perform(request(new byte[]{1}).param("question", "  ")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.calls.asr").value(0))
                .andExpect(jsonPath("$.calls.llm").value(0));
        mvc.perform(request(new byte[]{1}).param("question", "a".repeat(501))).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/reports")).andExpect(status().isBadRequest());
        mvc.perform(request(new byte[]{1}).file("paper", new byte[]{2})).andExpect(status().isBadRequest());
        try (var files = Files.walk(root)) {
            assertThat(files.filter(Files::isRegularFile).count()).isEqualTo(before);
        }
    }

    @Test
    void rejectsImageOnlyAndTooManyPages(@TempDir Path tmp) throws Exception {
        for (int pages : new int[]{1, 21}) {
            var file = tmp.resolve(pages + ".pdf");
            try (var doc = new PDDocument()) {
                for (int i = 0; i < pages; i++) doc.addPage(new PDPage());
                doc.save(file.toFile());
            }
            assertThatThrownBy(() -> new PdfTextExtractor().extract(file))
                    .isInstanceOf(BusinessException.class)
                    .extracting("code").isEqualTo(pages == 1 ? "PDF_TEXT_EMPTY" : "MATERIAL_TOO_LONG");
        }
    }
}
