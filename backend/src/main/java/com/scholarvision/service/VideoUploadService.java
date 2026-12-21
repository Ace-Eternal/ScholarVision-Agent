package com.scholarvision.service;

import com.scholarvision.exception.BusinessException;
import com.scholarvision.storage.FileStorageService;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import static org.springframework.http.HttpStatus.*;

@Service
public class VideoUploadService {
    static final int CONCURRENCY = 3;
    private static final int CHUNK = 5 * 1024 * 1024;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final FileStorageService storage;
    private final MaterialService materials;
    private final UploadSlots slots;
    private final UploadProgress progress;

    VideoUploadService(JdbcTemplate db, TransactionTemplate tx, FileStorageService storage,
                       MaterialService materials, UploadSlots slots, UploadProgress progress) {
        this.db = db;
        this.tx = tx;
        this.storage = storage;
        this.materials = materials;
        this.slots = slots;
        this.progress = progress;
    }

    public record Init(String fileName, long fileSize, String fileSha256) {}
    public record Task(String uploadId, int chunkSize, int totalChunks, int maxConcurrency, Instant expiresAt,
                       String status, String fileName, String fileSha256, long fileSize, String videoId, List<Integer> uploadedParts) {}
    public record Receipt(int index, long size, String sha256) {}
    private record Upload(String name, long size, byte[] digest, int chunk, int count, Instant expiry) {
        long length(int index) {
            if (index < 0 || index >= count) {
                throw new BusinessException(BAD_REQUEST, "INVALID_PART_INDEX", "分片编号越界");
            }
            return Math.min(chunk, size - (long) index * chunk);
        }
    }
    private record Part(int index, int size, byte[] digest, String key) {}
    private record Merge(Upload upload, List<Part> parts) {}

    public static class MissingParts extends RuntimeException {
        public final List<Integer> indices;

        MissingParts(List<Integer> indices) {
            this.indices = indices;
        }
    }

    private byte[] digest(String hex) {
        if (hex == null || !hex.matches("[a-fA-F0-9]{64}")) {
            throw new BusinessException(BAD_REQUEST, "INVALID_DIGEST", "SHA-256 格式错误");
        }
        return HexFormat.of().parseHex(hex);
    }

    public Task create(long user, Init init) {
        long size = init.fileSize;
        if (size <= 0) throw new BusinessException(BAD_REQUEST, "INVALID_FILE_SIZE", "文件不能为空");
        if (size > 2L * 1024 * 1024 * 1024) {
            throw new BusinessException(PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "视频不能超过 2 GiB");
        }
        if (init.fileName == null || init.fileName.length() > 255
                || !init.fileName.toLowerCase(Locale.ROOT).endsWith(".mp4")) {
            throw new BusinessException(UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE_TYPE", "请选择文件名不超过 255 个字符的 MP4");
        }
        storage.requireMinio();
        byte[] hash = digest(init.fileSha256);
        String taskId = tx.execute(transaction -> {
            db.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, user);
            var active = db.queryForList("""
                    SELECT upload_id FROM video_uploads WHERE user_id=? AND file_size=? AND file_sha256=?
                    AND status IN ('UPLOADING','MERGING') AND expires_at>NOW() ORDER BY created_at DESC LIMIT 1
                    """, String.class, user, size, hash);
            if (!active.isEmpty()) return active.getFirst();
            return insert(user, init, hash);
        });
        return status(user, taskId);
    }

    private String insert(long user, Init init, byte[] hash) {
        String id = UUID.randomUUID().toString();
        long size = init.fileSize;
        int count = (int) Math.ceilDiv(size, CHUNK);
        db.update("""
                INSERT INTO video_uploads(upload_id,user_id,file_name,file_size,file_sha256,chunk_size,total_chunks,status,expires_at)
                VALUES (?,?,?,?,?,?,?,'UPLOADING',NOW() + INTERVAL 24 HOUR)
                """, id, user, init.fileName, size, hash, CHUNK, count);
        return id;
    }

    private Task lookup(long user, String id) {
        if (!id.matches("[0-9a-f-]{36}")) throw notFound();
        var rows = db.query("""
                SELECT u.*, UNIX_TIMESTAMP(u.expires_at) AS expiry, u.expires_at<=NOW() AS expired, v.id AS live_video
                FROM video_uploads u LEFT JOIN videos v ON v.id=u.video_id AND v.user_id=u.user_id AND v.deleted_at IS NULL
                WHERE u.user_id=? AND u.upload_id=?
                """, (rs, n) -> {
            String state = rs.getString("status");
            if (state.equals("COMPLETED")) {
                if (rs.getString("live_video") == null) throw new BusinessException(GONE, "VIDEO_DELETED", "原视频已删除");
            } else if (state.equals("ABORTED") || state.equals("FAILED")) {
                throw new BusinessException(GONE, "UPLOAD_" + state, "上传任务已结束");
            } else if (rs.getBoolean("expired") || state.equals("EXPIRED")) {
                throw new BusinessException(GONE, "UPLOAD_EXPIRED", "上传任务已过期");
            }
            return new Task(id, rs.getInt("chunk_size"), rs.getInt("total_chunks"), CONCURRENCY,
                    Instant.ofEpochSecond(rs.getLong("expiry")), state, rs.getString("file_name"),
                    HexFormat.of().formatHex(rs.getBytes("file_sha256")), rs.getLong("file_size"),
                    rs.getString("video_id"), new ArrayList<>());
        }, user, id);
        if (rows.isEmpty()) throw notFound();
        return rows.getFirst();
    }

    public Task status(long user, String id) {
        Task initial = lookup(user, id);
        if (!initial.status.equals("UPLOADING")) return initial;
        try (var lock = progress.lock(id, true)) {
            Task current = lookup(user, id);
            if (current.status.equals("UPLOADING")) {
                for (Part part : parts(id)) {
                    if (storage.hasPart(part.key, part.size)) {
                        current.uploadedParts.add(part.index);
                    } else {
                        db.update("DELETE FROM video_upload_parts WHERE upload_id=? AND part_index=? AND object_key=?",
                                id, part.index, part.key);
                    }
                }
                progress.reconcile(current);
            }
            return current;
        }
    }

    public void abandon(long user, String id) {
        lookup(user, id);
        try (var lock = progress.lock(id, true)) {
            tx.executeWithoutResult(status -> {
                task(user, id, true);
                db.update("UPDATE video_uploads SET status='ABORTED' WHERE upload_id=?", id);
            });
            progress.clear(id);
        }
    }

    private Upload task(long user, String id, boolean lock) {
        // NOW() 取语句开始时间，等待行锁之后需要重新读取数据库时间。
        if (lock) {
            db.queryForList("SELECT upload_id FROM video_uploads WHERE user_id=? AND upload_id=? FOR UPDATE",
                    String.class, user, id);
        }
        var current = lookup(user, id);
        if (current.status.equals("MERGING")) throw new BusinessException(CONFLICT, "UPLOAD_MERGING", "正在合并视频");
        if (!current.status.equals("UPLOADING")) throw new BusinessException(CONFLICT, "UPLOAD_NOT_WRITABLE", "上传任务已结束");
        return new Upload(current.fileName, current.fileSize, digest(current.fileSha256), current.chunkSize,
                current.totalChunks, current.expiresAt);
    }

    private BusinessException notFound() {
        return new BusinessException(NOT_FOUND, "UPLOAD_NOT_FOUND", "上传任务不存在");
    }

    private MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // 限制实际读取长度，即使请求头声明错误也不会持续写入磁盘。
    private byte[] copy(InputStream input, OutputStream output, long length, byte[] expected) throws IOException {
        var hash = sha256();
        byte[] buffer = new byte[65536];
        while (length > 0) {
            int read = input.read(buffer, 0, (int) Math.min(length, buffer.length));
            if (read < 0) throw wrongSize();
            hash.update(buffer, 0, read);
            output.write(buffer, 0, read);
            length -= read;
        }
        if (input.read() != -1) throw wrongSize();
        byte[] actual = hash.digest();
        if (!Arrays.equals(actual, expected)) {
            throw new BusinessException(UNPROCESSABLE_ENTITY, "PART_DIGEST_MISMATCH", "分片摘要不一致");
        }
        return actual;
    }

    private BusinessException wrongSize() {
        return new BusinessException(BAD_REQUEST, "INVALID_PART_SIZE", "分片长度错误");
    }

    public Receipt part(long user, String id, int index, long size, String hex, InputStream input) throws IOException {
        task(user, id, false);
        try (var lock = progress.lock(id, false)) {
            return writePart(user, id, index, size, hex, input);
        }
    }

    private Receipt writePart(long user, String id, int index, long size, String hex, InputStream input) throws IOException {
        Upload upload = task(user, id, false);
        long length = upload.length(index);
        if (size != length) throw wrongSize();
        byte[] expected = digest(hex);
        try (var permit = slots.acquire(user, false); var work = storage.begin(user)) {
            byte[] actual;
            try (var out = Files.newOutputStream(work.video())) {
                actual = copy(input, out, length, expected);
            }
            String key = work.savePart(id, index);
            tx.executeWithoutResult(status -> {
                work.enlist();
                task(user, id, true);
                var previous = db.queryForList("SELECT sha256 FROM video_upload_parts WHERE upload_id=? AND part_index=?",
                        byte[].class, id, index);
                if (previous.isEmpty()) {
                    db.update("""
                            INSERT INTO video_upload_parts(upload_id,part_index,size_bytes,sha256,object_key)
                            VALUES (?,?,?,?,?)
                            """, id, index, length, actual, key);
                    work.adoptPart(key);
                } else if (!Arrays.equals(previous.getFirst(), actual)) {
                    throw new BusinessException(CONFLICT, "PART_CONFLICT", "相同编号的分片内容不同");
                }
            });
            progress.confirm(id, index, upload.expiry);
            return new Receipt(index, length, HexFormat.of().formatHex(actual));
        }
    }

    private List<Part> parts(String id) {
        return db.query("""
                SELECT part_index,size_bytes,sha256,object_key FROM video_upload_parts
                WHERE upload_id=? ORDER BY part_index
                """, (rs, n) -> new Part(rs.getInt(1), rs.getInt(2), rs.getBytes(3), rs.getString(4)), id);
    }

    private Merge prepare(long user, String id) {
        Upload upload = task(user, id, true);
        var parts = parts(id);
        List<Integer> missing = new ArrayList<>();
        int next = 0;
        for (Part part : parts) {
            if (part.size != upload.length(part.index)) throw wrongSize();
            while (next < part.index) missing.add(next++);
            next++;
        }
        while (next < upload.count) missing.add(next++);
        if (!missing.isEmpty()) throw new MissingParts(missing);
        db.update("UPDATE video_uploads SET status='MERGING' WHERE upload_id=?", id);
        return new Merge(upload, parts);
    }

    public MaterialService.Card complete(long user, String id) throws IOException {
        Task initial = lookup(user, id);
        if (initial.status.equals("COMPLETED")) return replay(user, initial);
        try (var lock = progress.lock(id, true)) {
            Task current = lookup(user, id);
            if (current.status.equals("COMPLETED")) return replay(user, current);
            var result = merge(user, id);
            progress.clear(id);
            return result;
        }
    }

    private MaterialService.Card replay(long user, Task task) {
        return MaterialService.Card.from(materials.video(user, Long.parseLong(task.videoId)));
    }

    private MaterialService.Card merge(long user, String id) throws IOException {
        try (var permit = slots.acquire(user, true); var work = storage.begin(user)) {
            Merge merge = tx.execute(status -> prepare(user, id));
            try {
                var hash = sha256();
                try (var out = new DigestOutputStream(Files.newOutputStream(work.video()), hash)) {
                    for (Part part : merge.parts) {
                        try (var input = storage.openPart(part.key)) {
                            copy(input, out, part.size, part.digest);
                        }
                    }
                }
                byte[] actual = hash.digest();
                if (Files.size(work.video()) != merge.upload.size || !Arrays.equals(actual, merge.upload.digest)) {
                    throw new BusinessException(UNPROCESSABLE_ENTITY, "FILE_DIGEST_MISMATCH", "完整视频摘要不一致");
                }
                return materials.saveMerged(work, user, id, merge.upload.name, actual);
            } catch (IOException | RuntimeException error) {
                String state = error instanceof BusinessException failure && failure.status == UNPROCESSABLE_ENTITY
                        ? "FAILED" : "UPLOADING";
                db.update("UPDATE video_uploads SET status=? WHERE upload_id=? AND status='MERGING'", state, id);
                throw error;
            }
        }
    }

    // 批量选取待清理对象，删除成功后再移除记录。多实例重复删除同一个对象安全。
    @Scheduled(fixedDelay = 10000)
    void cleanup() {
        if (!storage.supportsChunks()) return;
        db.update("UPDATE video_uploads SET status='EXPIRED' WHERE status='UPLOADING' AND expires_at<=NOW()");
        // 进程中断后租约会失效。正在合并的账号本轮跳过。
        for (long user : db.queryForList("""
                SELECT DISTINCT user_id FROM video_uploads WHERE status='MERGING' AND expires_at<=NOW()
                """, Long.class)) {
            try (var permit = slots.tryAcquire(user, true)) {
                if (permit != null) db.update("""
                        UPDATE video_uploads SET status='EXPIRED'
                        WHERE user_id=? AND status='MERGING' AND expires_at<=NOW()
                        """, user);
            }
        }
        record Cleanup(String upload, int index, String key) {}
        var parts = db.query("""
                SELECT p.upload_id,p.part_index,p.object_key FROM video_upload_parts p JOIN video_uploads u USING(upload_id)
                WHERE u.status IN ('COMPLETED','EXPIRED','FAILED','ABORTED') LIMIT 500
                """, (rs, n) -> new Cleanup(rs.getString(1), rs.getInt(2), rs.getString(3)));
        for (var part : parts) {
            storage.removePart(part.key);
            db.update("DELETE FROM video_upload_parts WHERE upload_id=? AND part_index=?", part.upload, part.index);
        }
        db.update("""
                DELETE FROM video_uploads WHERE expires_at<=NOW()-INTERVAL 1 DAY AND status IN ('EXPIRED','FAILED','ABORTED')
                AND NOT EXISTS (SELECT 1 FROM video_upload_parts p WHERE p.upload_id=video_uploads.upload_id)
                """);
    }
}
