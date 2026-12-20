package com.scholarvision;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/scholarvision_test")
@AutoConfigureMockMvc
@Transactional
class ReportApiTest {
    @Test
    void listsEmptyDatabase(@Autowired MockMvc mvc)
            throws Exception {
        mvc.perform(get("/api/reports")).andExpect(status().isOk()).andExpect(content().string("[]"));
    }

    @Test
    void ordersAndProjectsRows(@Autowired MockMvc mvc, @Autowired JdbcTemplate db) throws Exception {
        for (String name : new String[]{"原版.pdf", "新版.pdf"}) {
            db.update("""
                INSERT INTO reports (video_name, video_path, paper_name, paper_path, audio_path,
                    question, transcript, paper_text, answer, analysis_mode, created_at)
                VALUES ('report.mp4','v',?,'p','a','是否一致？','文字','论文','回答','MOCK','2026-12-20 10:00:00')
                """, name);
        }
        mvc.perform(get("/api/reports")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].paperName").value("新版.pdf"))
                .andExpect(jsonPath("$[1].paperName").value("原版.pdf"))
                .andExpect(jsonPath("$[0].analysisMode").value("MOCK"))
                .andExpect(jsonPath("$[0].answer").doesNotExist())
                .andExpect(jsonPath("$[0].paperText").doesNotExist());
    }
}

