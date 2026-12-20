package com.scholarvision;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties = {"scholarvision.auth.failure-seconds=6", "scholarvision.auth.session-seconds=2"})
class AccountSessionTest extends AuthenticatedMvcTestBase {
    @Test
    void registrationAndDuplicate() throws Exception {
        account("register", username, "short").andExpect(status().isBadRequest());
        account("register", username, password).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber()).andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        account("register", " " + username.toUpperCase(java.util.Locale.ROOT) + " ", password)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM users WHERE username=?", Integer.class, username))
                .isEqualTo(1);
    }

    @Test
    void samePasswordUsesDistinctSalts() throws Exception {
        account("register", username, password).andExpect(status().isCreated());
        account("register", "b" + username, password).andExpect(status().isCreated());
        assertThat(db.queryForObject("SELECT COUNT(DISTINCT password_hash) FROM users WHERE username IN (?,?)",
                Integer.class, username, "b" + username)).isEqualTo(2);
    }

    @Test
    void corsPreflightDoesNotRequireLogin() throws Exception {
        mvc.perform(options("/api/reports").header("Origin", "http://127.0.0.1:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://127.0.0.1:5173"));
    }

    @Test
    void logoutOnlyRevokesPresentedToken() throws Exception {
        var first = registerAndLogin(username);
        var second = login(username);
        mvc.perform(post("/api/user/logout").header("Authorization", first)).andExpect(status().isNoContent());
        mvc.perform(get("/api/reports").header("Authorization", first)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_INVALID"));
        mvc.perform(get("/api/reports").header("Authorization", second)).andExpect(status().isOk());
    }

    @Test
    void tokenExpires() throws Exception {
        var bearer = registerAndLogin(username);
        mvc.perform(get("/api/reports").header("Authorization", bearer)).andExpect(status().isOk());
        await().pollInSameThread().atMost(Duration.ofSeconds(6)).untilAsserted(() ->
                mvc.perform(get("/api/reports").header("Authorization", bearer))
                        .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_INVALID")));
    }

    @Test
    void failureWindowIsPerAccountAndExpires() throws Exception {
        account("register", username, password).andExpect(status().isCreated());
        for (int attempt = 0; attempt < 5; attempt++) {
            account("login", username, "incorrect").andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
        account("login", username, password).andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After")).andExpect(jsonPath("$.code").value("LOGIN_THROTTLED"));
        registerAndLogin("other_" + username);
        await().pollInSameThread().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                account("login", username, password).andExpect(status().isOk()));
    }

    @Test
    void anonymousBlockedBeforeValidation() throws Exception {
        mvc.perform(multipart("/api/reports")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.calls.asr").value(0)).andExpect(jsonPath("$.calls.llm").value(0));
        mvc.perform(get("/api/reports/1").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/reports").header("Authorization", registerAndLogin(username)))
                .andExpect(status().isBadRequest());
    }
}
