package com.scholarvision;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MaterialUploadTest extends AuthenticatedMvcTestBase {
    private String auth;

    @BeforeEach
    void signIn() throws Exception {
        auth = registerAndLogin(username);
    }

    private static final Path SAMPLE = Path.of("../fixtures/v0.1");
    @TempDir static Path root;
    @MockitoSpyBean AsrClient asr;
    @MockitoSpyBean LlmClient llm;

    @DynamicPropertySource
    static void isolatedStorage(DynamicPropertyRegistry registry) {
        registry.add("scholarvision.storage", () -> root.toString());
    }

    private MockMultipartHttpServletRequestBuilder request(byte[] paper) throws Exception {
        var form = multipart("/api/reports");
        form.header("Authorization", auth);
        return form
                .file(new MockMultipartFile("video", "report.mp4", "video/mp4",
                        Files.readAllBytes(SAMPLE.resolve("report.mp4"))))
                .file(new MockMultipartFile("paper", "paper.pdf", "application/pdf", paper));
    }

    private JsonNode submit(String filename) throws Exception {
        // 音轨只在处理期间存在，在交给 ASR 时校验实际编码。
        doAnswer(call -> {
            Path path = call.getArgument(0);
            var format = AudioSystem.getAudioFileFormat(path.toFile()).getFormat();
            assertThat(format.getSampleRate()).isEqualTo(16000);
            assertThat(format.getChannels()).isEqualTo(1);
            assertThat(format.getSampleSizeInBits()).isEqualTo(16);
            return call.callRealMethod();
        }).when(asr).transcribe(any());
        var result = mvc.perform(request(Files.readAllBytes(SAMPLE.resolve(filename)))
                        .param("question", " 提升多少个百分点？ "))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.analysisMode").value("MOCK"))
                .andExpect(jsonPath("$.calls.asr").value(1))
                .andExpect(jsonPath("$.calls.llm").value(1))
                .andExpect(jsonPath("$.question").value("提升多少个百分点？"))
                .andExpect(jsonPath("$.id").isNumber()).andReturn();
        var body = json.readTree(result.getResponse().getContentAsByteArray());
        for (String field : new String[]{"paperPath", "videoPath", "audioPath"}) {
            assertThat(body.has(field)).isFalse();
        }
        var paths = db.queryForMap("SELECT paper_path, video_path, audio_path FROM reports WHERE id=? AND user_id=?",
                body.get("id").asLong(), owner(username));
        assertThat(root.resolve(paths.get("paper_path").toString())).hasSameBinaryContentAs(SAMPLE.resolve(filename));
        assertThat(root.resolve(paths.get("video_path").toString())).hasSameBinaryContentAs(SAMPLE.resolve("report.mp4"));
        assertThat(paths.get("audio_path")).isEqualTo("");
        assertThat(root.resolve("tmp")).isEmptyDirectory();
        assertThat(body.get("audioSeconds").asDouble()).isCloseTo(70, within(0.1));
        return body;
    }

    @Test
    void sameNamesBelongToDifferentUsers() throws Exception {
        var alice = submit("paper-v1.pdf");
        var aliceAuth = auth;
        auth = registerAndLogin("b" + username);
        var bob = response(mvc.perform(request(Files.readAllBytes(SAMPLE.resolve("paper-v1.pdf")))
                        .param("question", "乙的问题").param("userId", Long.toString(owner(username))))
                .andExpect(status().isCreated()));
        long a = alice.required("id").asLong();
        long b = bob.required("id").asLong();
        assertThat(db.queryForObject("SELECT user_id FROM reports WHERE id=?", Long.class, b))
                .isEqualTo(owner("b" + username));
        assertThat(db.queryForObject("SELECT COUNT(DISTINCT video_path) FROM reports WHERE id IN (?,?)",
                Integer.class, a, b)).isEqualTo(2);
        checkOwner(aliceAuth, a, b);
        checkOwner(auth, b, a);
    }

    private void checkOwner(String bearer, long own, long other) throws Exception {
        mvc.perform(get("/api/reports").header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(own));
        mvc.perform(get("/api/reports/{id}", own).header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.videoPath").doesNotExist());
        mvc.perform(get("/api/reports/{id}", other).header("Authorization", bearer))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("REPORT_NOT_FOUND"))
                .andExpect(jsonPath("$.answer").doesNotExist());
    }

    @Test
    void sameNamesDifferentDocuments() throws Exception {
        var first = submit("paper-v1.pdf");
        var second = submit("paper-v2.pdf");
        long id = first.get("id").asLong();
        assertThat(id).isPositive().isLessThan(second.get("id").asLong());
        assertThat(db.queryForObject("SELECT answer FROM reports WHERE id=?", String.class, id))
                .isEqualTo(first.get("answer").asText());
        var response = mvc.perform(get("/api/reports/{id}", id).header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.calls.asr").value(0))
                .andExpect(jsonPath("$.calls.llm").value(0)).andReturn();
        var detail = json.readTree(response.getResponse().getContentAsByteArray());
        for (String field : new String[]{"id","question","paperText","transcript","answer","analysisMode",
                "createdAt","prompt"}) {
            assertThat(detail.get(field)).isEqualTo(first.get(field));
        }
        assertThat(db.queryForObject("SELECT COUNT(DISTINCT paper_path) FROM reports WHERE user_id=?", Integer.class, owner(username))).isEqualTo(2);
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
        mvc.perform(get("/api/reports").header("Authorization", auth)).andExpect(status().isOk());
        mvc.perform(get("/api/reports/0").header("Authorization", auth)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/reports/invalid").header("Authorization", auth)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/reports/9223372036854775807").header("Authorization", auth)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("REPORT_NOT_FOUND"));
        verifyNoInteractions(asr, llm);
    }

    @Test
    void rejectsInvalidRequestsAndRemovesPartialFiles() throws Exception {
        Integer rows = db.queryForObject("SELECT COUNT(*) FROM reports", Integer.class);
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
        mvc.perform(multipart("/api/reports").header("Authorization", auth)).andExpect(status().isBadRequest());
        mvc.perform(request(new byte[]{1}).file("paper", new byte[]{2})).andExpect(status().isBadRequest());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM reports", Integer.class)).isEqualTo(rows);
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
