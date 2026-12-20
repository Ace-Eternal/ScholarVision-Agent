package com.scholarvision;

import com.scholarvision.mapper.PaperMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OriginalRollbackTest extends AuthenticatedMvcTestBase {
    @TempDir static Path root;
    @MockitoBean PaperMapper papers;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("scholarvision.storage", () -> root.toString());
        registry.add("scholarvision.backend", () -> "local");
    }

    // 让业务事务自行结束，不能等测试框架回滚后才检查副本。
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rollsBackAfterMaterialInsert(boolean report) throws Exception {
        String auth = registerAndLogin(username);
        long user = owner(username);
        when(papers.selectOne(any())).thenThrow(new DataIntegrityViolationException("模拟入库失败"));
        var request = multipart(report ? "/api/reports" : "/api/papers");
        Path samples = Path.of("../fixtures/v0.1");
        request.file(new MockMultipartFile(report ? "paper" : "file", "paper.pdf", "application/pdf",
                Files.readAllBytes(samples.resolve("paper-v1.pdf"))));
        if (report) {
            request.file(new MockMultipartFile("video", "report.mp4", "video/mp4",
                    Files.readAllBytes(samples.resolve("report.mp4"))));
            request.param("question", "再次核对");
        }
        mvc.perform(request.header("Authorization", auth))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("DATABASE_ERROR"));
        verify(papers).selectOne(any());
        for (String table : new String[]{"papers", "videos", "reports"}) {
            assertThat(db.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE user_id=?",
                    Integer.class, user)).isZero();
        }
        try (var paths = Files.walk(root)) {
            assertThat(paths.filter(Files::isRegularFile)).isEmpty();
        }
    }
}
