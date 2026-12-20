package com.scholarvision;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LibraryApiTest extends AuthenticatedMvcTestBase {
    @TempDir static Path root;
    @Autowired SqlSession sqlSession;
    private String auth;
    private long user;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry properties) {
        properties.add("scholarvision.storage", root::toString);
    }

    @BeforeEach
    void signIn() throws Exception {
        auth = registerAndLogin(username);
        user = owner(username);
    }

    private void addVideo(long owner, int n, String name) {
        db.update("""
                INSERT INTO videos(user_id,file_name,file_path,size_bytes,sha256)
                VALUES (?,?,'sample',100,UNHEX(SHA2(?,256)))
                """, owner, name, Integer.toString(n));
    }

    private JsonNode page(String cursor) throws Exception {
        // 测试事务覆盖多个请求，JdbcTemplate 修改夹具不会通知 MyBatis 清理会话缓存。
        sqlSession.clearCache();
        var request = get("/api/videos").header("Authorization", auth);
        if (cursor != null) request.param("before", cursor);
        return response(mvc.perform(request).andExpect(status().isOk()));
    }

    @Test
    void keepsOriginalSetAcrossInsertAndScopesBeforeLimit() throws Exception {
        registerAndLogin("b" + username);
        long other = owner("b" + username);
        for (int i = 1; i <= 50; i++) {
            addVideo(user, i, "same.mp4");
            addVideo(other, i, "same.mp4");
        }
        var expected = db.queryForList("SELECT id FROM videos WHERE user_id=? ORDER BY id DESC", Long.class, user);
        var seen = new ArrayList<Long>();
        String cursor = null;
        for (int count : new int[]{24, 24, 2}) {
            var result = page(cursor);
            var items = result.required("items");
            assertThat(items.size()).isEqualTo(count);
            items.forEach(item -> seen.add(item.required("id").asLong()));
            assertThat(result.required("hasMore").booleanValue()).isEqualTo(count == 24);
            if (count == 24) {
                cursor = result.required("nextBefore").textValue();
                assertThat(cursor).isEqualTo(seen.getLast().toString());
            } else {
                assertThat(result.required("nextBefore").isNull()).isTrue();
            }
            if (seen.size() == 24) addVideo(user, 51, "new.mp4");
        }
        assertThat(seen).containsExactlyElementsOf(expected);
        assertThat(page(null).at("/items/0/fileName").asText()).isEqualTo("new.mp4");
    }

    @Test
    void probesExtraRowAndUsesStrictNumericBoundary() throws Exception {
        assertThat(page(null).required("items").size()).isZero();
        for (int i = 1; i <= 24; i++) addVideo(user, i, "same.mp4");
        assertThat(page(null).required("hasMore").asBoolean()).isFalse();
        addVideo(user, 25, "same.mp4");
        String boundary = page(null).required("nextBefore").textValue();
        assertThat(boundary).isNotBlank();
        db.update("DELETE FROM videos WHERE user_id=? AND id=?", user, Long.valueOf(boundary));
        assertThat(page(boundary).required("items").size()).isEqualTo(1);
        for (String value : new String[]{"-1", "0", "abc", "9223372036854775808"}) {
            mvc.perform(get("/api/videos").header("Authorization", auth).param("before", value))
                    .andExpect(status().isBadRequest());
        }
        for (String value : new String[]{"0", "101", "abc"}) {
            mvc.perform(get("/api/papers").header("Authorization", auth).param("limit", value))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/videos").header("Authorization", auth).param("q", "x".repeat(256)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/videos")).andExpect(status().isUnauthorized());
    }

    @Test
    void searchesByLiteralSubstringAndKeepsLongIdentifiers() throws Exception {
        addVideo(user, 1, "lecture100xa.mp4");
        addVideo(user, 2, "Lecture100%_!.mp4");
        for (String q : new String[]{"%", "_", "!", " lecture100%_! "}) {
            mvc.perform(get("/api/videos").header("Authorization", auth).param("q", q))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].fileName").value("Lecture100%_!.mp4"))
                    .andExpect(jsonPath("$.items[0].id").isString())
                    .andExpect(jsonPath("$.items[0].filePath").doesNotExist())
                    .andExpect(jsonPath("$.items[0].sha256").doesNotExist());
        }
        assertThat(page("9223372036854775807").required("items").size()).isEqualTo(2);
    }

    private String upload(String type, String sample, String name) throws Exception {
        var file = new MockMultipartFile("file", name, type.equals("videos") ? "video/mp4" : "application/pdf",
                Files.readAllBytes(Path.of("../fixtures/v0.1", sample)));
        var card = response(mvc.perform(multipart("/api/" + type).file(file).header("Authorization", auth))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").isString()));
        return card.required("id").textValue();
    }

    private ResultActions ask(String video, String paper) throws Exception {
        return mvc.perform(post("/api/reports/from-materials").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(
                        Map.of("videoId", video, "paperId", paper, "question", "研究发现？"))));
    }

    @Test
    void reusesBothMaterialsAndRejectsForeignReferences() throws Exception {
        String video = upload("videos", "report.mp4", "video.mp4");
        String paper = upload("papers", "paper-v1.pdf", "paper.pdf");
        assertThat(upload("papers", "paper-v1.pdf", "alias.pdf")).isEqualTo(paper);
        assertThat(upload("papers", "paper-v2.pdf", "paper.pdf")).isNotEqualTo(paper);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM reports WHERE user_id=?", Integer.class, user)).isZero();
        for (int i = 0; i < 2; i++) {
            ask(video, paper).andExpect(status().isCreated()).andExpect(jsonPath("$.calls.asr").value(1))
                    .andExpect(jsonPath("$.calls.llm").value(1));
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM reports WHERE user_id=? AND video_id=? AND paper_id=?",
                Integer.class, user, video, paper)).isEqualTo(2);
        auth = registerAndLogin("b" + username);
        String otherVideo = upload("videos", "report.mp4", "video.mp4");
        String otherPaper = upload("papers", "paper-v1.pdf", "paper.pdf");
        assertThat(otherVideo).isNotEqualTo(video);
        assertThat(otherPaper).isNotEqualTo(paper);
        ask(otherVideo, paper).andExpect(status().isNotFound());
        ask(video, otherPaper).andExpect(status().isNotFound());
        ask("0", otherPaper).andExpect(status().isBadRequest());
    }
}
