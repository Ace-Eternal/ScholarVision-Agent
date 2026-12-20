package com.scholarvision.migration;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import javax.sql.DataSource;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
class DatabaseMigration {
    @Bean
    V3__BackfillMaterials backfill(@Value("${scholarvision.storage}") String storage) {
        return new V3__BackfillMaterials(Path.of(storage).toAbsolutePath().normalize());
    }

    @Bean
    FlywayMigrationStrategy guardedMigration(DataSource source, V3__BackfillMaterials backfill,
            @Value("${scholarvision.baseline-v1}") boolean allowBaseline) {
        return flyway -> {
            var db = new JdbcTemplate(source);
            Set<String> tables = new HashSet<>(db.queryForList("""
                    SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE()
                    """, String.class));
            boolean managed = tables.remove("flyway_schema_history");
            if (managed || !tables.isEmpty()) {
                Integer version = managed ? db.queryForObject("""
                        SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1
                        """, Integer.class) : Integer.valueOf(1);
                if (version == null || version < 1 || version > 3) {
                    throw new IllegalStateException("无法确认 Flyway 历史版本，请检查备份与失败记录");
                }
                verify(db, tables, version >= 2);
                if (!managed && (!allowBaseline || !MigrationVersion.fromVersion("1")
                        .equals(flyway.getConfiguration().getBaselineVersion()))) {
                    throw new IllegalStateException("已识别 V0.2a，请备份后显式设置 SV_BASELINE_V1=true");
                }
                if (version < 3) backfill.preflight(db);
                if (!managed) flyway.baseline();
            }
            flyway.migrate();
            flyway.validate();
        };
    }

    // Flyway 校验迁移文件，另核对实际表结构，防止空历史接管未知业务库。
    private static void verify(JdbcTemplate db, Set<String> tables, boolean modern) {
        var expected = modern ? Set.of("reports", "users", "videos", "papers") : Set.of("reports", "users");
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
                case "users" -> "username:varchar(32) password_hash:varchar(255)";
                case "reports" -> "user_id:bigint? video_name:varchar(255) video_path:varchar(512) "
                        + "paper_name:varchar(255) paper_path:varchar(512) audio_path:varchar(512) "
                        + "question:varchar(500) transcript:longtext paper_text:longtext answer:longtext analysis_mode:varchar(16)";
                default -> "user_id:bigint file_name:varchar(255) file_path:varchar(512) size_bytes:bigint sha256:binary(32)";
            };
            String layout = "id:bigint+ " + fields + " created_at:datetime=CURRENT_TIMESTAMP"
                    + (modern && table.equals("reports") ? " video_id:bigint? paper_id:bigint?" : "");
            if (!layout.equals(String.join(" ", columns))) {
                throw new IllegalStateException(table + " 列定义不匹配，预期 " + layout + "，实际 " + columns);
            }
            Set<String> required = new HashSet<>(Set.of("U:id@"));
            Set<String> references = new HashSet<>();
            if (!table.equals("users")) references.add("user_id->users(id)");
            switch (table) {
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
                    required.add("U:user_id,sha256");
                    required.add("U:user_id,id");
                }
            }
            if (!required.equals(new HashSet<>(indexes)) || !references.equals(new HashSet<>(keys))) {
                throw new IllegalStateException(table + " 索引或外键不匹配，实际 " + indexes + " " + keys);
            }
        }
    }
}
