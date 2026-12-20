package com.scholarvision.migration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

final class V3__BackfillMaterials extends BaseJavaMigration {
    private final Path root;

    V3__BackfillMaterials(Path root) {
        this.root = root;
    }

    void preflight(JdbcTemplate db) {
        var errors = new ArrayList<String>();
        db.query("""
                SELECT r.id,r.user_id,r.video_path,r.paper_path,u.id owner_id
                FROM reports r LEFT JOIN users u ON u.id=r.user_id WHERE r.user_id IS NOT NULL
                """, (RowCallbackHandler) rs -> {
            long id = rs.getLong("id");
            long owner = rs.getLong("user_id");
            if (rs.getObject("owner_id") == null) errors.add("报告 " + id + " 账号不存在");
            for (String column : new String[]{"video_path", "paper_path"}) {
                try {
                    original(owner, rs.getString(column));
                } catch (IOException | IllegalArgumentException ex) {
                    errors.add("报告 " + id + " " + column + " 原件不存在、不可读或归属冲突");
                }
            }
        });
        if (!errors.isEmpty()) throw new IllegalStateException(String.join("；", errors));
    }

    private Path original(long owner, String relative) throws IOException {
        Path file = root.resolve(relative).normalize();
        Path folder = root.resolve("users").resolve(Long.toString(owner));
        if (!file.startsWith(folder) || !file.toRealPath().startsWith(root.toRealPath()
                .resolve("users").resolve(Long.toString(owner))) || !Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new IOException("原件归属或可读性校验失败");
        }
        return file;
    }

    @Override
    public void migrate(Context context) {
        var db = new JdbcTemplate(new SingleConnectionDataSource(context.getConnection(), true));
        db.query("""
                SELECT id,user_id,video_name,video_path,paper_name,paper_path,created_at
                FROM reports WHERE user_id IS NOT NULL ORDER BY id
                """, (RowCallbackHandler) rs -> {
            long owner = rs.getLong("user_id");
            long report = rs.getLong("id");
            for (String kind : new String[]{"video", "paper"}) {
                String table = kind + "s";
                String relative = rs.getString(kind + "_path");
                try {
                    Path file = original(owner, relative);
                    var hash = MessageDigest.getInstance("SHA-256");
                    try (var input = Files.newInputStream(file)) {
                        input.transferTo(new DigestOutputStream(java.io.OutputStream.nullOutputStream(), hash));
                    }
                    byte[] digest = hash.digest();
                    // 只允许内部固定的两种表名，按最早报告保留首份原件。
                    db.update("INSERT INTO " + table + " (user_id,file_name,file_path,size_bytes,sha256,created_at)"
                                    + " VALUES (?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
                            owner, rs.getString(kind + "_name"), relative, Files.size(file), digest, rs.getTimestamp("created_at"));
                    long id = db.queryForObject("SELECT id FROM " + table + " WHERE user_id=? AND sha256=?",
                            Long.class, owner, digest);
                    db.update("UPDATE reports SET " + kind + "_id=? WHERE id=? AND user_id=?", id, report, owner);
                } catch (IOException | NoSuchAlgorithmException ex) {
                    throw new IllegalStateException("回填报告 " + report + " 的 " + kind + " 失败", ex);
                }
            }
        });
        Integer missing = db.queryForObject("""
                SELECT COUNT(*) FROM reports r
                LEFT JOIN videos v ON v.user_id=r.user_id AND v.id=r.video_id
                LEFT JOIN papers p ON p.user_id=r.user_id AND p.id=r.paper_id
                WHERE r.user_id IS NOT NULL AND (v.id IS NULL OR p.id IS NULL)
                """, Integer.class);
        if (missing != 0) throw new IllegalStateException("回填后仍有 " + missing + " 份报告缺少所属资料");
    }
}
