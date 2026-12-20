package com.scholarvision;

import com.scholarvision.exception.BusinessException;
import com.scholarvision.storage.FileStorageService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.transaction.support.TransactionSynchronization.*;

class OriginalStorageTest {
    @TempDir Path root;
    private HttpServer server;
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final MockMultipartFile sample = new MockMultipartFile("file", new byte[]{1, 2, 3});
    private boolean failPaper;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String key = exchange.getRequestURI().getPath();
                byte[] body = exchange.getRequestBody().readAllBytes();
                if (exchange.getRequestURI().getQuery() != null) {
                    byte[] region = "<LocationConstraint>us-east-1</LocationConstraint>".getBytes();
                    exchange.getResponseHeaders().set("Content-Type", "application/xml");
                    exchange.sendResponseHeaders(200, region.length);
                    exchange.getResponseBody().write(region);
                    return;
                }
                switch (exchange.getRequestMethod()) {
                    case "PUT" -> {
                        if (failPaper && key.contains("/papers/")) {
                            exchange.sendResponseHeaders(403, -1);
                            return;
                        }
                        objects.put(key, body);
                        exchange.getResponseHeaders().set("ETag", "test");
                        exchange.sendResponseHeaders(200, -1);
                    }
                    case "GET" -> {
                        byte[] bytes = objects.get(key);
                        exchange.sendResponseHeaders(200, bytes.length);
                        exchange.getResponseBody().write(bytes);
                    }
                    case "DELETE" -> {
                        objects.remove(key);
                        exchange.sendResponseHeaders(204, -1);
                    }
                    default -> exchange.sendResponseHeaders(405, -1);
                }
            }
        });
        server.start();
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void stop() {
        TransactionSynchronizationManager.clearSynchronization();
        server.stop(0);
    }

    private FileStorageService instance(String name, String mode) {
        return new FileStorageService(root.resolve(name).toString(), mode,
                "http://127.0.0.1:" + server.getAddress().getPort(), "sv-test", "test", "test-only");
    }

    @Test
    void compensatesFirstUploadWhenSecondFails() {
        failPaper = true;
        try (var work = instance("a", "minio").begin(7)) {
            work.write(sample, true);
            assertThat(objects).hasSize(1);
            assertThatThrownBy(() -> work.write(sample, false)).isInstanceOf(BusinessException.class)
                    .extracting("code").isEqualTo("STORAGE_UNAVAILABLE");
        }
        assertThat(objects).isEmpty();
        assertThat(root.resolve("a/tmp")).isEmptyDirectory();
    }

    @ParameterizedTest
    @ValueSource(ints = {STATUS_ROLLED_BACK, STATUS_UNKNOWN, STATUS_COMMITTED})
    void respectsTransactionOutcome(int status) {
        try (var work = instance("a", "minio").begin(7)) {
            var video = work.write(sample, true);
            work.write(sample, false);
            work.enlist();
            work.adopt(video.reference());
            TransactionSynchronizationUtils.triggerAfterCompletion(status);
        }
        assertThat(objects).hasSize(status == STATUS_UNKNOWN ? 2 : status == STATUS_COMMITTED ? 1 : 0);
    }

    @Test
    void readsAcrossRootsAndKeepsLegacyFiles() throws Exception {
        String ref;
        try (var work = instance("a", "minio").begin(7)) {
            ref = work.write(sample, true).reference();
            work.enlist();
            work.adopt(ref);
            TransactionSynchronizationUtils.triggerAfterCompletion(STATUS_COMMITTED);
        }
        String legacy = "users/7/20261220/old/paper.pdf";
        Path path = root.resolve("b").resolve(legacy);
        Files.createDirectories(path.getParent());
        Files.write(path, sample.getBytes());
        var b = instance("b", "local");
        try (var work = b.begin(7)) {
            assertThat(work.read(ref, true)).hasBinaryContent(sample.getBytes());
            assertThat(work.read(legacy, false)).isEqualTo(path);
        }
        try (var work = b.begin(8)) {
            assertThatThrownBy(() -> work.read(ref, true)).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> work.read(legacy, false)).isInstanceOf(BusinessException.class);
        }
        assertThat(path).exists();
        assertThat(root.resolve("b/tmp")).isEmptyDirectory();
    }
}
