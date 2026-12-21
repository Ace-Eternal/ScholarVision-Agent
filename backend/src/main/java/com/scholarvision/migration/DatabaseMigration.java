package com.scholarvision.migration;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

@Configuration(proxyBeanMethods = false)
class DatabaseMigration {
    @Bean
    V3__BackfillMaterials backfill(@Value("${scholarvision.storage}") String storage) {
        return new V3__BackfillMaterials(Path.of(storage).toAbsolutePath().normalize());
    }

    @Bean
    FlywayMigrationStrategy guardedMigration(DataSource source, V3__BackfillMaterials backfill,
            @Value("${scholarvision.baseline-v1}") boolean allowBaseline) {
        return flyway -> withMigrationLock(source, db -> {
            Set<String> tables = new HashSet<>(db.queryForList("""
                    SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE()
                    """, String.class));
            boolean managed = tables.remove("flyway_schema_history");
            if (managed || !tables.isEmpty()) {
                Integer version = managed ? db.queryForObject("""
                        SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1
                        """, Integer.class) : Integer.valueOf(1);
                if (version == null || version < 1 || version > 6) {
                    throw new IllegalStateException("无法确认 Flyway 历史版本，请检查备份与失败记录");
                }
                verify(db, tables, version);
                if (!managed && (!allowBaseline || !MigrationVersion.fromVersion("1")
                        .equals(flyway.getConfiguration().getBaselineVersion()))) {
                    throw new IllegalStateException("已识别 V0.2a，请备份后显式设置 SV_BASELINE_V1=true");
                }
                if (version < 3) backfill.preflight(db);
                if (!managed) flyway.baseline();
            }
            flyway.migrate();
            flyway.validate();
        });
    }

    // MySQL 命名锁属于连接。预检和释放锁复用同一连接，Flyway 自行管理迁移连接。
    private static void withMigrationLock(DataSource source, Consumer<JdbcTemplate> migrate) {
        new JdbcTemplate(source).execute((ConnectionCallback<Void>) connection -> {
            var db = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            String name = db.queryForObject("SELECT SHA2(CONCAT('scholarvision:migrate:', DATABASE()), 256)", String.class);
            if (!Integer.valueOf(1).equals(db.queryForObject("SELECT GET_LOCK(?, 60)", Integer.class, name))) {
                throw new IllegalStateException("未获得数据库迁移锁，请检查其他实例的迁移进度");
            }
            try {
                migrate.accept(db);
            } finally {
                if (!Integer.valueOf(1).equals(db.queryForObject("SELECT RELEASE_LOCK(?)", Integer.class, name))) {
                    throw new IllegalStateException("数据库迁移锁释放失败");
                }
            }
            return null;
        });
    }

    // Flyway 校验迁移文件，另核对实际表结构，防止空历史接管未知业务库。
    private static void verify(JdbcTemplate db, Set<String> tables, int version) {
        boolean modern = version >= 2;
        var expected = new HashSet<>(Set.of("reports", "users"));
        if (modern) expected.addAll(Set.of("videos", "papers"));
        if (version >= 4) expected.add("storage_cleanup");
        if (version >= 5) expected.addAll(Set.of("video_uploads", "video_upload_parts"));
        if (version >= 6) expected.add("analysis_tasks");
        if (!tables.equals(expected)) {
            throw new IllegalStateException("未知数据库结构，预期 " + expected + "，实际 " + tables);
        }
        for (String table : tables) {
            String engine = db.queryForObject("""
                    SELECT IF(table_collation LIKE 'utf8mb4%',engine,'') FROM information_schema.tables
                    WHERE table_schema=DATABASE() AND table_name=?
                    """, String.class, table);
            if (!"InnoDB".equals(engine)) throw new IllegalStateException(table + " 需要 InnoDB/utf8mb4");
            var columns = db.queryForList("""
                    SELECT CONCAT(column_name, ':', LOWER(column_type),
                        IF(is_nullable='YES','?',''), IF(extra LIKE '%auto_increment%','+',''),
                        IFNULL(CONCAT('=',UPPER(column_default)),'')) FROM information_schema.columns
                    WHERE table_schema=DATABASE() AND table_name=? ORDER BY ordinal_position
                    """, String.class, table);
            var indexes = db.queryForList("""
                    SELECT CONCAT(IF(non_unique=0,'U:','I:'),GROUP_CONCAT(
                        CONCAT(column_name,IF(collation='D','-',''),IF(sub_part IS NULL,'','*'),
                        IF(index_name='PRIMARY','@',''))
                        ORDER BY seq_in_index)) FROM information_schema.statistics
                    WHERE table_schema=DATABASE() AND table_name=? AND is_visible='YES'
                    GROUP BY index_name,non_unique
                    """, String.class, table);
            var keys = db.queryForList("""
                    SELECT CONCAT(GROUP_CONCAT(column_name ORDER BY ordinal_position),'->',referenced_table_name,
                        '(',GROUP_CONCAT(referenced_column_name ORDER BY ordinal_position),')')
                    FROM information_schema.key_column_usage
                    WHERE table_schema=DATABASE() AND table_name=? AND referenced_table_schema=DATABASE()
                    GROUP BY constraint_name,referenced_table_name
                    """, String.class, table);
            String fields = switch (table) {
                case "analysis_tasks" -> "user_id:bigint video_id:bigint paper_id:bigint question:varchar(500) "
                        + "status:varchar(16) report_id:bigint? error_message:varchar(512)? started_at:datetime(6)? finished_at:datetime(6)?";
                case "video_uploads" -> "upload_id:char(36) user_id:bigint file_name:varchar(255) file_size:bigint "
                        + "file_sha256:binary(32) chunk_size:int total_chunks:int status:varchar(16) video_id:bigint?";
                case "video_upload_parts" -> "upload_id:char(36) part_index:int size_bytes:int sha256:binary(32) object_key:varchar(512)";
                case "storage_cleanup" -> "user_id:bigint video_id:bigint object_path:varchar(512) "
                        + "status:varchar(16)=PENDING error_message:varchar(512)?";
                case "users" -> "username:varchar(32) password_hash:varchar(255)";
                case "reports" -> "user_id:bigint? video_name:varchar(255) video_path:varchar(512) "
                        + "paper_name:varchar(255) paper_path:varchar(512) audio_path:varchar(512) "
                        + "question:varchar(500) transcript:longtext paper_text:longtext answer:longtext analysis_mode:varchar(16)";
                default -> "user_id:bigint file_name:varchar(255) file_path:varchar(512) size_bytes:bigint sha256:binary(32)";
            };
            boolean upload = table.equals("video_uploads") || table.equals("video_upload_parts");
            String layout = (upload ? "" : "id:bigint+ ") + fields + " created_at:datetime=CURRENT_TIMESTAMP"
                    + (modern && table.equals("reports") ? " video_id:bigint? paper_id:bigint?" : "");
            if (table.equals("analysis_tasks")) {
                layout = layout.replace("created_at:datetime=CURRENT_TIMESTAMP", "created_at:datetime(6)=CURRENT_TIMESTAMP(6)");
            }
            if (table.equals("video_uploads")) layout += " expires_at:datetime";
            boolean media = version >= 4 && table.equals("videos");
            if (media) layout += " cover_path:varchar(512)? duration_ms:bigint? has_audio:tinyint(1)?"
                    + " deleted_at:datetime? active_digest:binary(32)?";
            if (table.equals("storage_cleanup")) layout += " updated_at:datetime=CURRENT_TIMESTAMP";
            if (!layout.equals(String.join(" ", columns))) {
                throw new IllegalStateException(table + " 列定义不匹配，预期 " + layout + "，实际 " + columns);
            }
            Set<String> required = new HashSet<>();
            if (!upload) required.add("U:id@");
            Set<String> references = new HashSet<>();
            if (!table.equals("users") && !table.equals("video_upload_parts")) references.add("user_id->users(id)");
            switch (table) {
                case "analysis_tasks" -> required.add("I:user_id");
                case "video_uploads" -> required.addAll(Set.of("U:upload_id@", "I:user_id", "I:status,expires_at"));
                case "video_upload_parts" -> {
                    required.add("U:upload_id@,part_index@");
                    references.add("upload_id->video_uploads(upload_id)");
                }
                case "storage_cleanup" -> {
                    required.add("U:user_id,video_id,object_path");
                    references.add("user_id,video_id->videos(user_id,id)");
                }
                case "users" -> required.add("U:username");
                case "reports" -> {
                    required.add("I:created_at-,id-");
                    required.add("I:user_id,created_at-,id-");
                    if (modern) {
                        required.add("I:user_id,video_id");
                        required.add("I:user_id,paper_id");
                        references.add("user_id,video_id->videos(user_id,id)");
                        references.add("user_id,paper_id->papers(user_id,id)");
                    }
                }
                default -> {
                    required.add(media ? "U:user_id,active_digest" : "U:user_id,sha256");
                    required.add("U:user_id,id");
                }
            }
            if (!required.equals(new HashSet<>(indexes)) || !references.equals(new HashSet<>(keys))) {
                throw new IllegalStateException(table + " 索引或外键不匹配，实际 " + indexes + " " + keys);
            }
        }
    }
}
