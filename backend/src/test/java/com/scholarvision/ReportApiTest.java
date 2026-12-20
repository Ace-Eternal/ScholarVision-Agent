package com.scholarvision;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ReportApiTest extends AuthenticatedMvcTestBase {
    private String auth;

    @BeforeEach
    void signIn() throws Exception {
        auth = registerAndLogin(username);
    }

    @Test
    void listsEmptyDatabase() throws Exception {
        mvc.perform(get("/api/reports").header("Authorization", auth)).andExpect(status().isOk()).andExpect(content().string("[]"));
    }

    @Test
    void doesNotExposeLegacyReports() throws Exception {
        db.update("""
                INSERT INTO reports(video_name,video_path,paper_name,paper_path,audio_path,question,
                  transcript,paper_text,answer,analysis_mode)
                VALUES('old.mp4','v','old.pdf','p','a','历史问题','文字','论文','回答','MOCK')
                """);
        Long id = db.queryForObject("SELECT id FROM reports WHERE user_id IS NULL", Long.class);
        mvc.perform(get("/api/reports").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(content().string("[]"));
        mvc.perform(get("/api/reports/{id}", id).header("Authorization", auth))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("REPORT_NOT_FOUND"));
    }

    @Test
    void ordersAndProjectsRows() throws Exception {
        for (String name : new String[]{"原版.pdf", "新版.pdf"}) {
            db.update("""
                INSERT INTO reports (user_id, video_name, video_path, paper_name, paper_path, audio_path,
                    question, transcript, paper_text, answer, analysis_mode, created_at)
                VALUES (?, 'report.mp4','v',?,'p','a','是否一致？','文字','论文','回答','MOCK','2026-12-20 10:00:00')
                """, owner(username), name);
        }
        mvc.perform(get("/api/reports").header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].paperName").value("新版.pdf"))
                .andExpect(jsonPath("$[1].paperName").value("原版.pdf"))
                .andExpect(jsonPath("$[0].analysisMode").value("MOCK"))
                .andExpect(jsonPath("$[0].answer").doesNotExist())
                .andExpect(jsonPath("$[0].paperText").doesNotExist());
    }
}

