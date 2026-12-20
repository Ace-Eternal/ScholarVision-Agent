package com.scholarvision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scholarvision.client.AsrClient;
import com.scholarvision.client.LlmClient;
import com.scholarvision.client.mock.MockAsrClient;
import com.scholarvision.client.mock.MockLlmClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import static java.nio.file.StandardOpenOption.*;
import static org.assertj.core.api.Assertions.*;

// 通过 Maven 显式选择，普通 test 不会启动实验或创建实验库。
class BenchmarkIT {
    private static final String QUESTION = "视频与论文是否一致？";
    private static final Path SAMPLE = Path.of("../fixtures/v0.1");
    private final ObjectMapper json = new ObjectMapper();
    private final String run = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
            + "_" + UUID.randomUUID().toString().substring(0, 8);
    private final String database = "sv_bench_" + run;
    private final Path out = Path.of("../.local/benchmarks/v0.2a", run).toAbsolutePath().normalize();
    private final List<ObjectNode> rows = new ArrayList<>();
    private final int count = Boolean.getBoolean("bench.smoke") ? 1 : 5;

    @Test
    void baseline() throws Exception {
        Files.createDirectories(out);
        System.out.println("实验目录 " + out);
        var config = json.createObjectNode().put("runId", run).put("database", database)
                .put("java", System.getProperty("java.version")).put("os", System.getProperty("os.name"))
                .put("version", "V0.2a").put("sampleId", "sample-001").put("question", QUESTION)
                .put("video", SAMPLE.resolve("report.mp4").toString())
                .put("paper", SAMPLE.resolve("paper-v1.pdf").toString())
                .put("videoSha256", digest("report.mp4")).put("paperSha256", digest("paper-v1.pdf"))
                .put("pid", ProcessHandle.current().pid()).put("parallelRequests", 2)
                .put("serialPerGroup", count).put("warmupPerGroup", 1).put("retries", 0);
        json.writerWithDefaultPrettyPrinter().writeValue(out.resolve("config.json").toFile(), config);
        for (int delay : new int[]{200, 1000}) {
            group("delay-" + delay, "NORMAL", "SLOW", delay);
        }
        group("parallel", "SLOW", "NORMAL", 0);
        for (String scenario : List.of("FAIL_FIRST", "ALWAYS_FAIL", "EMPTY")) {
            group("asr-" + scenario, scenario, "NORMAL", 0);
            group("llm-" + scenario, "NORMAL", scenario, 0);
        }
        BenchmarkSummary.write(out, rows);
    }

    private String digest(String file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(SAMPLE.resolve(file))));
    }

    static void requireMockEnvironment(Environment env) {
        for (String key : List.of("OPENAI_API_KEY", "DASHSCOPE_API_KEY", "DEEPSEEK_API_KEY",
                "SV_ASR_API_KEY", "SV_LLM_API_KEY", "spring.ai.openai.api-key",
                "scholarvision.asr.api-key", "scholarvision.llm.api-key")) {
            if (!env.getProperty(key, "").isBlank()) {
                throw new IllegalStateException("本地实验不加载模型密钥，请移除配置 " + key);
            }
        }
    }

    private void group(String name, String asr, String llm, int delay) throws Exception {
        // 每组使用全新 Spring 上下文与随机本机端口，禁止沿用外部模型或业务数据源。
        var builder = new SpringApplicationBuilder(ScholarVisionApplication.class)
                .profiles("benchmark").initializers(context -> requireMockEnvironment(context.getEnvironment()));
        try (var app = (ServletWebServerApplicationContext) builder.run(
                "--server.address=127.0.0.1", "--server.port=0",
                "--spring.datasource.url=jdbc:mysql://127.0.0.1:3306/" + database
                        + "?createDatabaseIfNotExist=true&connectionTimeZone=LOCAL",
                "--scholarvision.storage=" + out.resolve("files"),
                "--scholarvision.auth.prefix=" + database,
                "--scholarvision.mock.fail-asr=false", "--scholarvision.mock.fail-llm=false",
                "--scholarvision.mock.asr.scenario=" + asr, "--scholarvision.mock.llm.scenario=" + llm,
                "--scholarvision.mock.asr.delay-ms=" + (name.equals("parallel") ? 100 : 0),
                "--scholarvision.mock.llm.delay-ms=" + delay,
                "--logging.file.name=" + out.resolve("server.log"))) {
            assertThat(app.getBean(AsrClient.class)).isExactlyInstanceOf(MockAsrClient.class);
            assertThat(app.getBean(LlmClient.class)).isExactlyInstanceOf(MockLlmClient.class);
            var db = app.getBean(JdbcTemplate.class);
            assertThat(db.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(database);
            new ResourceDatabasePopulator(new FileSystemResource("../database/schema.sql"))
                    .execute(app.getBean(DataSource.class));
            var client = authenticatedClient(app.getWebServer().getPort());
            var batch = new Batch(name, asr, llm, delay, client, db);
            if (delay > 0) {
                check(batch, "warmup", 0, null);
                for (int i = 1; i <= count; i++) check(batch, "serial", i, null);
            } else if (name.equals("parallel")) {
                parallel(batch);
            } else {
                String error = name.startsWith("asr") ? "ASR_FAILED" : "LLM_FAILED";
                check(batch, "fault", 1, error);
                check(batch, "fault", 2, name.endsWith("FAIL_FIRST") ? null : error);
            }
            client.post().uri("/api/user/logout").retrieve().toBodilessEntity();
        }
    }

    // 每组独立用户，注册与登录均在计时前完成，不写入原始报告。
    private RestClient authenticatedClient(int port) {
        var client = RestClient.create("http://127.0.0.1:" + port);
        var credentials = Map.of("username", "bench_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12),
                "password", UUID.randomUUID().toString());
        client.post().uri("/api/user/register").body(credentials).retrieve().toBodilessEntity();
        var login = client.post().uri("/api/user/login").body(credentials).retrieve().body(JsonNode.class);
        return client.mutate().defaultHeaders(headers -> headers.setBearerAuth(login.required("token").asText()))
                .build();
    }

    private record Batch(String name, String asr, String llm, int delay, RestClient client, JdbcTemplate db) {
        int reports() {
            return db.queryForObject("SELECT COUNT(*) FROM reports", Integer.class);
        }
    }

    private void check(Batch batch, String phase, int index, String error) throws Exception {
        int before = batch.reports();
        var row = request(batch, phase, index);
        int delta = batch.reports() - before;
        row.put("rowsAdded", delta);
        verify(batch, row, error);
        assertThat(delta).isEqualTo(error == null ? 1 : 0);
    }

    private void parallel(Batch batch) throws Exception {
        int before = batch.reports();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> request(batch, "parallel", 1));
            var two = pool.submit(() -> request(batch, "parallel", 2));
            var a = one.get();
            var b = two.get();
            verify(batch, a, null);
            verify(batch, b, null);
            assertThat(a.get("reportId")).isNotEqualTo(b.get("reportId"));
        }
        assertThat(batch.reports() - before).isEqualTo(2);
    }

    private ObjectNode request(Batch batch, String phase, int index) throws Exception {
        String id = run + "-" + batch.name + "-" + phase + "-" + index;
        var form = new LinkedMultiValueMap<String, Object>();
        form.add("video", new FileSystemResource(SAMPLE.resolve("report.mp4")));
        form.add("paper", new FileSystemResource(SAMPLE.resolve("paper-v1.pdf")));
        form.add("question", QUESTION);
        var post = batch.client.post().uri("/api/reports").header("X-Request-Id", id)
                .contentType(MediaType.MULTIPART_FORM_DATA).body(form);
        long start = System.nanoTime();
        var response = post.retrieve().onStatus(status -> status.isError(), (req, res) -> {})
                .toEntity(byte[].class);
        double httpMs = (System.nanoTime() - start) / 1_000_000.0;
        JsonNode body = json.readTree(response.getBody());
        var headers = response.getHeaders();
        assertThat(headers.getFirst("X-Request-Id")).isEqualTo(id);
        var row = (ObjectNode) json.readTree(headers.getFirst("X-Report-Timings"));
        row.put("runId", run).put("sampleId", "sample-001").put("requestId", id)
                .put("group", batch.name).put("phase", phase).put("warmup", phase.equals("warmup"))
                .put("asrScenario", batch.asr).put("llmScenario", batch.llm)
                .put("asrDelayMs", phase.equals("parallel") ? 100 : 0).put("configuredDelayMs", batch.delay)
                .put("httpMs", httpMs).put("httpStatus", response.getStatusCode().value())
                .put("asrCalls", body.at("/calls/asr").asInt(-1)).put("llmCalls", body.at("/calls/llm").asInt(-1))
                .put("paidCalls", 0).put("success", response.getStatusCode().value() == 201)
                .put("promptMatches", matches(body)).put("realQuality", "未验证");
        row.set("reportId", body.get("id"));
        row.set("errorCode", body.get("code"));
        return row;
    }

    private boolean matches(JsonNode body) {
        String prompt = body.path("prompt").asText();
        String paper = body.path("paperText").asText();
        String transcript = body.path("transcript").asText();
        return "MOCK".equals(body.path("analysisMode").asText()) && !transcript.isBlank()
                && paper.contains("84") && prompt.contains(transcript) && prompt.contains(paper)
                && prompt.contains(QUESTION) && body.path("answer").asText().contains(prompt.length() + " 个字符");
    }

    private void verify(Batch batch, ObjectNode row, String error) throws Exception {
        Files.writeString(out.resolve("requests.jsonl"), row + "\n", CREATE, APPEND);
        rows.add(row);
        boolean asrFailed = "ASR_FAILED".equals(error);
        assertThat(row.path("httpStatus").asInt()).isEqualTo(error == null ? 201 : 502);
        assertThat(row.get("errorCode").asText(null)).isEqualTo(error);
        assertThat(row.get("asrCalls").asInt()).isEqualTo(1);
        assertThat(row.get("llmCalls").asInt()).isEqualTo(asrFailed ? 0 : 1);
        for (String key : List.of("serviceMs", "storageMs", "audioExtractMs", "asrMs")) {
            assertThat(row.get(key).isNumber()).as(key).isTrue();
        }
        for (String key : List.of("pdfExtractMs", "promptBuildMs", "llmMs")) {
            assertThat(row.get(key).isNull()).as(key).isEqualTo(asrFailed);
        }
        assertThat(row.get("dbInsertMs").isNull()).isEqualTo(error != null);
        assertThat(row.get("reportId").isNull()).isEqualTo(error != null);
        if (error == null) {
            assertThat(row.get("promptMatches").asBoolean()).isTrue();
            assertThat(row.get("asrMs").asDouble()).isGreaterThanOrEqualTo(row.get("asrDelayMs").asDouble() - 1);
            assertThat(row.get("llmMs").asDouble()).isGreaterThanOrEqualTo(batch.delay - 1.0);
            assertThat(batch.db.queryForObject("SELECT analysis_mode FROM reports WHERE id=?",
                    String.class, row.get("reportId").asLong())).isEqualTo("MOCK");
        }
    }
}
