package com.scholarvision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
    }

    @Test
    void rejectsInvalidRequestsAndRemovesPartialFiles() throws Exception {
        long before;
        try (var files = Files.walk(root)) {
            before = files.filter(Files::isRegularFile).count();
        }
        var bad = request(new byte[]{1, 2});
        mvc.perform(bad.param("question", "问题")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PDF_INVALID"));
        mvc.perform(request(new byte[]{1}).param("question", "  ")).andExpect(status().isBadRequest());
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
