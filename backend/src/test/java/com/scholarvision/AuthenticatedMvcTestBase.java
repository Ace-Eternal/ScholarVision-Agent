package com.scholarvision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 每次测试进程独享库和会话命名空间。失败时不打印含口令或令牌的请求与响应。
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Transactional
abstract class AuthenticatedMvcTestBase {
    private static final String RUN = "sv_test_" + UUID.randomUUID().toString().replace("-", "");

    @DynamicPropertySource
    static void isolatedResources(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:3306/" + RUN
                + "?createDatabaseIfNotExist=true&connectionTimeZone=LOCAL");
        properties.add("spring.sql.init.mode", () -> "always");
        properties.add("spring.sql.init.schema-locations", () -> "file:../database/schema.sql");
        properties.add("scholarvision.auth.prefix", () -> RUN);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    final String password = UUID.randomUUID().toString();
    final String username = "user_" + UUID.randomUUID().toString().substring(0, 8);

    ResultActions account(String operation, String name, String secret) throws Exception {
        return mvc.perform(post("/api/user/" + operation).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", name, "password", secret))));
    }

    JsonNode response(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    String registerAndLogin(String name) throws Exception {
        account("register", name, password).andExpect(status().isCreated());
        return login(name);
    }

    String login(String name) throws Exception {
        return "Bearer " + response(account("login", name, password).andExpect(status().isOk()))
                .required("token").asText();
    }

    long owner(String name) {
        return db.queryForObject("SELECT id FROM users WHERE username=?", Long.class, name);
    }
}
