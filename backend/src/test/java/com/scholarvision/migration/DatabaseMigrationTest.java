package com.scholarvision.migration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.callback.BaseCallback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.assertj.core.api.Assertions.*;

class DatabaseMigrationTest {
    @TempDir Path root;
    private JdbcTemplate db;
    private Flyway flyway;
    private final DatabaseMigration config = new DatabaseMigration();

    @BeforeEach
    void createSandbox() {
        String database = "sv_test_migration_" + UUID.randomUUID().toString().replace("-", "");
        var source = new DriverManagerDataSource();
        source.setUrl("jdbc:mysql://127.0.0.1:3306/" + database + "?createDatabaseIfNotExist=true");
        var environment = new org.springframework.core.env.StandardEnvironment();
        org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor.applyTo(environment);
        source.setUsername(environment.getRequiredProperty("spring.datasource.username"));
        source.setPassword(environment.getProperty("spring.datasource.password", ""));
        db = new JdbcTemplate(source);
        flyway = Flyway.configure().dataSource(source).javaMigrations(config.backfill(root.toString())).load();
    }

    private void run(boolean baseline) {
        config.guardedMigration(db.getDataSource(), config.backfill(root.toString()), baseline).migrate(flyway);
    }

    private void legacy() {
        new ResourceDatabasePopulator(new FileSystemResource("../database/schema.sql")).execute(db.getDataSource());
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    @Test
    void secondStartupWaitsForInitialMigrationBeforeCheckingSchema() throws Exception {
        var started = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        // 在历史表创建后、第一条迁移执行前，启动另一个真实的 Flyway 实例。
        var first = Flyway.configure().dataSource(db.getDataSource()).javaMigrations(config.backfill(root.toString()))
                .callbacks(new BaseCallback() {
                    @Override public boolean supports(Event event, Context context) {
                        return event == Event.BEFORE_EACH_MIGRATE;
                    }

                    @Override public void handle(Event event, Context context) {
                        started.countDown();
                        try {
                            assertThat(resume.await(10, TimeUnit.SECONDS)).isTrue();
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(ex);
                        }
                    }
                }).load();
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var migrating = workers.submit(() -> config.guardedMigration(db.getDataSource(),
                    config.backfill(root.toString()), false).migrate(first));
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            var second = workers.submit(() -> run(false));
            try {
                assertThatThrownBy(() -> second.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
            } finally {
                resume.countDown();
            }
            migrating.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertThat(count("flyway_schema_history")).isEqualTo(4);
    }

    @Test
    void createsEmptySchemaOnceAndDetectsModifiedChecksum() {
        run(false);
        run(false);
        assertThat(count("flyway_schema_history")).isEqualTo(4);
        db.update("UPDATE flyway_schema_history SET checksum=0 WHERE version='2'");
        assertThatThrownBy(() -> run(false)).hasMessageContaining("checksum");
    }

    @Test
    void refusesUnknownSchemaAndReleasesLockBeforeReturningConnection() throws Exception {
        legacy();
        db.execute("ALTER TABLE reports ADD extra_field BIGINT");
        // 保持原连接存活，避免连接断开时 MySQL 自动释放锁掩盖问题。
        try (var connection = db.getDataSource().getConnection()) {
            var source = new SingleConnectionDataSource(connection, true);
            var strategy = config.guardedMigration(source, config.backfill(root.toString()), true);
            assertThatThrownBy(() -> strategy.migrate(flyway)).hasMessageContaining("reports");
            assertThat(db.queryForObject(
                    "SELECT IS_FREE_LOCK(SHA2(CONCAT('scholarvision:migrate:', DATABASE()), 256))",
                    Integer.class)).isOne();
        }
        assertThat(db.queryForList("SHOW TABLES", String.class)).containsExactlyInAnyOrder("users", "reports");
    }

    @Test
    void preflightsFilesThenBackfillsWithoutReassigningUnownedRows() throws Exception {
        legacy();
        db.update("INSERT INTO users(username,password_hash) VALUES ('fixture','local')");
        String dir = "users/1/20261220/sample/";
        for (Long owner : new Long[]{null, 1L, 1L}) {
            db.update("""
                    INSERT INTO reports(user_id,video_name,video_path,paper_name,paper_path,audio_path,question,
                        transcript,paper_text,answer,analysis_mode)
                    VALUES (?,'talk.mp4',?,'paper.pdf',?,'a','问题','转写','论文','答案','MOCK')
                    """, owner, dir + "video.mp4", dir + "paper.pdf");
        }
        assertThatThrownBy(() -> run(false)).hasMessageContaining("SV_BASELINE_V1");
        assertThatThrownBy(() -> run(true)).hasMessageContaining("报告 2");
        assertThat(db.queryForList("SHOW TABLES", String.class)).containsExactlyInAnyOrder("users", "reports");
        Files.createDirectories(root.resolve(dir));
        Files.copy(Path.of("../fixtures/v0.1/report.mp4"), root.resolve(dir + "video.mp4"));
        Files.copy(Path.of("../fixtures/v0.1/paper-v1.pdf"), root.resolve(dir + "paper.pdf"));
        run(true);
        run(false);
        assertThat(count("reports")).isEqualTo(3);
        assertThat(count("videos")).isOne();
        assertThat(count("papers")).isOne();
        assertThat(db.queryForList("SELECT id FROM reports WHERE video_id IS NULL AND paper_id IS NULL", Long.class))
                .containsExactly(1L);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM reports WHERE video_id IS NOT NULL AND paper_id IS NOT NULL",
                Integer.class)).isEqualTo(2);
    }
}
