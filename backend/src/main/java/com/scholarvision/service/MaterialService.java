package com.scholarvision.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.scholarvision.entity.Material;
import com.scholarvision.entity.Report;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.mapper.PaperMapper;
import com.scholarvision.mapper.ReportMapper;
import com.scholarvision.mapper.VideoMapper;
import com.scholarvision.media.AudioExtractor;
import com.scholarvision.media.PdfTextExtractor;
import com.scholarvision.storage.FileStorageService;
import com.scholarvision.storage.FileStorageService.Original;
import com.scholarvision.storage.FileStorageService.Work;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import static org.springframework.http.HttpStatus.*;

@Service
public class MaterialService {
    public enum Kind {
        VIDEO("videos", ".mp4", 50), PAPER("papers", ".pdf", 10);
        final String table;
        final String suffix;
        final int maxMiB;

        Kind(String table, String suffix, int maxMiB) {
            this.table = table;
            this.suffix = suffix;
            this.maxMiB = maxMiB;
        }

        void validate(MultipartFile file) {
            if (file.isEmpty()) throw new BusinessException(BAD_REQUEST, "FILE_MISSING", "文件不能为空");
            if (file.getSize() > maxMiB * 1024L * 1024) {
                throw new BusinessException(PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", suffix + " 文件不能超过 " + maxMiB + " MiB");
            }
            String name = file.getOriginalFilename();
            if (name != null && name.length() > 255) {
                throw new BusinessException(BAD_REQUEST, "INVALID_FILENAME", "文件名不能超过 255 个字符");
            }
            if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(suffix)) {
                throw new BusinessException(UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE_TYPE", "请上传 " + suffix + " 文件");
            }
        }
    }

    public record Card(String id, String fileName, long sizeBytes, LocalDateTime createdAt,
                       boolean hasCover, Long durationMs, Boolean hasAudio) {
        static Card from(Material item) {
            var video = item instanceof Material.Video v ? v : null;
            return new Card(item.id.toString(), item.fileName, item.sizeBytes, item.createdAt,
                    video != null && video.coverPath != null, video == null ? null : video.durationMs,
                    video == null ? null : video.hasAudio);
        }
    }
    public record Page(List<Card> items, boolean hasMore, String nextBefore, boolean chunkedVideos) {}

    private final VideoMapper videos;
    private final PaperMapper papers;
    private final ReportMapper reports;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final FileStorageService storage;
    private final AudioExtractor audio;
    private final PdfTextExtractor pdf;

    public MaterialService(VideoMapper videos, PaperMapper papers, ReportMapper reports, JdbcTemplate jdbc,
                           TransactionTemplate transactions, FileStorageService storage, AudioExtractor audio,
                           PdfTextExtractor pdf) {
        this.videos = videos;
        this.papers = papers;
        this.reports = reports;
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.storage = storage;
        this.audio = audio;
        this.pdf = pdf;
    }

    public Page list(Kind kind, long user, String limit, String before, String keyword) {
        long count = limit == null ? 24 : positive(limit);
        Long cursor = before == null ? null : positive(before);
        String q = keyword == null ? "" : keyword.strip();
        if (count > 100 || q.length() > 255) throw invalidPage();
        return kind == Kind.VIDEO ? query(videos, user, (int) count, cursor, q)
                : query(papers, user, (int) count, cursor, q);
    }

    private static BusinessException invalidPage() {
        return new BusinessException(BAD_REQUEST, "INVALID_PAGE", "请检查分页参数和搜索词长度");
    }

    private long positive(String input) {
        if (!input.matches("[1-9][0-9]{0,18}")) throw invalidPage();
        try {
            return Long.parseLong(input);
        } catch (NumberFormatException ex) {
            throw invalidPage();
        }
    }

    private <T extends Material> Page query(BaseMapper<T> mapper, long user, int limit, Long cursor, String keyword) {
        var filter = new QueryWrapper<T>().select(mapper == videos
                        ? "id,file_name,size_bytes,created_at,cover_path,duration_ms,has_audio"
                        : "id,file_name,size_bytes,created_at")
                .isNull(mapper == videos, "deleted_at")
                .eq("user_id", user).lt(cursor != null, "id", cursor);
        if (!keyword.isEmpty()) {
            String literal = keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
            filter.apply("file_name LIKE {0} ESCAPE '!'", "%" + literal + "%");
        }
        // 多取的一条只用于判断还有下一页，游标取展示末项。
        var rows = mapper.selectList(filter.orderByDesc("id").last("LIMIT " + (limit + 1)));
        var items = rows.stream().limit(limit).map(Card::from).toList();
        boolean more = rows.size() > limit;
        return new Page(items, more, more ? items.getLast().id() : null, storage.supportsChunks());
    }

    public Material.Video video(long user, long id) {
        return (Material.Video) owned(Kind.VIDEO, user, id);
    }

    Material owned(Kind kind, long user, long id) {
        Material item = kind == Kind.VIDEO
                ? videos.selectOne(new QueryWrapper<Material.Video>().eq("user_id", user).eq("id", id).isNull("deleted_at"))
                : papers.selectOne(new QueryWrapper<Material.Paper>().eq("user_id", user).eq("id", id));
        if (item == null) throw new BusinessException(NOT_FOUND, "MATERIAL_NOT_FOUND", "未找到指定资料");
        return item;
    }

    public Card upload(Kind kind, MultipartFile file, long user) {
        kind.validate(file);
        boolean video = kind == Kind.VIDEO;
        try (Work work = storage.begin(user)) {
            Original original = work.write(file, video);
            if (video) {
                var existing = videos.selectOne(new QueryWrapper<Material.Video>().eq("user_id", user)
                        .eq("active_digest", original.digest()));
                if (existing != null) return Card.from(existing);
            }
            if (!video) pdf.extract(original.path());
            Preview preview = video ? preview(work, original.path()) : null;
            return transactions.execute(status -> {
                work.enlist();
                Material saved = register(kind, user, original);
                if (video) attach(work, original, (Material.Video) saved, preview);
                work.adopt(saved.filePath);
                return Card.from(saved);
            });
        }
    }

    Card saveVideo(Work work, long user, String upload, String name, byte[] digest) {
        Preview preview = preview(work, work.video());
        Original original = work.publish(name, true, digest);
        return transactions.execute(status -> {
            work.enlist();
            var saved = (Material.Video) register(Kind.VIDEO, user, original);
            attach(work, original, saved, preview);
            work.adopt(saved.filePath);
            if (upload != null && jdbc.update("""
                    UPDATE video_uploads SET status='COMPLETED', video_id=?
                    WHERE upload_id=? AND user_id=? AND status='MERGING'
                    """, saved.id, upload, user) != 1) {
                throw new BusinessException(CONFLICT, "UPLOAD_NOT_WRITABLE", "上传任务状态已改变");
            }
            return Card.from(saved);
        });
    }

    private record Preview(AudioExtractor.Info info, String path) {}

    private Preview preview(Work work, java.nio.file.Path file) {
        var info = audio.inspect(file);
        try {
            audio.cover(file, work.cover(), info);
            return new Preview(info, work.saveCover());
        } catch (IOException | BusinessException ex) {
            org.slf4j.LoggerFactory.getLogger(MaterialService.class).warn("封面生成失败 {}", file, ex);
            return new Preview(info, null);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(SERVICE_UNAVAILABLE, "MEDIA_INTERRUPTED", "封面处理已中断");
        }
    }

    private void attach(Work work, Original original, Material.Video saved, Preview preview) {
        if (!original.reference().equals(saved.filePath)) return;
        saved.coverPath = preview.path();
        saved.durationMs = preview.info().durationMs();
        saved.hasAudio = preview.info().hasAudio();
        jdbc.update("UPDATE videos SET cover_path=?, duration_ms=?, has_audio=? WHERE id=?",
                saved.coverPath, saved.durationMs, saved.hasAudio, saved.id);
        if (saved.coverPath != null) work.adopt(saved.coverPath);
    }

    private Material register(Kind kind, long user, Original original) {
        // 表名仅由枚举决定。唯一键冲突时保留首个文件名和路径，当前读获取并发提交的资料。
        jdbc.update("INSERT INTO " + kind.table + " (user_id,file_name,file_path,size_bytes,sha256,created_at) "
                        + "VALUES (?,?,?,?,?,CURRENT_TIMESTAMP) ON DUPLICATE KEY UPDATE id=id",
                user, original.name(), original.reference(), original.size(), original.digest());
        return kind == Kind.VIDEO ? byDigest(videos, user, original.digest()) : byDigest(papers, user, original.digest());
    }

    private <T extends Material> T byDigest(BaseMapper<T> mapper, long user, byte[] digest) {
        return mapper.selectOne(new QueryWrapper<T>().eq("user_id", user)
                .eq(mapper == videos ? "active_digest" : "sha256", digest).last("FOR UPDATE"));
    }

    void saveReport(Report report, Work work, Original mp4, Original pdfFile, Long taskId) {
        if (report.videoId != null) {
            transactions.executeWithoutResult(status -> {
                lockVideo(report.userId, report.videoId);
                insert(report);
                // 报告与成功状态必须共同提交，更新失败时回滚报告。
                if (taskId != null && jdbc.update("""
                        UPDATE analysis_tasks SET status='SUCCEEDED', report_id=?, finished_at=NOW(6)
                        WHERE id=? AND user_id=? AND status='RUNNING'
                        """, report.id, taskId, report.userId) != 1) {
                    throw new IllegalStateException("任务已失去执行资格");
                }
            });
            return;
        }
        // 文件处理和模型调用均在事务外。资料引用与报告同步提交，提交后才可删除重复副本。
        Preview preview = preview(work, mp4.path());
        transactions.executeWithoutResult(status -> {
            work.enlist();
            Material v = register(Kind.VIDEO, report.userId, mp4);
            attach(work, mp4, (Material.Video) v, preview);
            Material p = register(Kind.PAPER, report.userId, pdfFile);
            report.videoId = v.id;
            report.videoPath = v.filePath;
            report.paperId = p.id;
            report.paperPath = p.filePath;
            insert(report);
            work.adopt(v.filePath);
            work.adopt(p.filePath);
        });
    }

    private Material.Video lockVideo(long user, long id) {
        var video = videos.selectOne(new QueryWrapper<Material.Video>().eq("user_id", user)
                .eq("id", id).isNull("deleted_at").last("FOR UPDATE"));
        if (video == null) throw new BusinessException(NOT_FOUND, "MATERIAL_NOT_FOUND", "未找到指定资料");
        return video;
    }

    public boolean deleteVideo(long user, long id) {
        var paths = transactions.execute(status -> {
            // 同一用户的删除按顺序检查共享对象，上传始终分配新对象键。
            jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, user);
            var video = lockVideo(user, id);
            jdbc.update("UPDATE videos SET deleted_at=NOW() WHERE id=?", id);
            var pending = new java.util.ArrayList<String>();
            for (String path : new String[]{video.filePath, video.coverPath}) {
                if (path == null || pending.contains(path)) continue;
                if (jdbc.queryForObject("""
                        SELECT COUNT(*) FROM videos WHERE user_id=? AND deleted_at IS NULL
                        AND (file_path=? OR cover_path=?)
                        """, Long.class, user, path, path) > 0) continue;
                jdbc.update("INSERT INTO storage_cleanup(user_id,video_id,object_path) VALUES (?,?,?)", user, id, path);
                pending.add(path);
            }
            return pending;
        });
        boolean complete = true;
        for (String path : paths) {
            String error = null;
            try {
                storage.remove(user, path);
            } catch (BusinessException | IOException ex) {
                error = ex instanceof BusinessException failure ? failure.code : "LOCAL_DELETE_FAILED";
                complete = false;
            }
            jdbc.update("UPDATE storage_cleanup SET status=?,error_message=? WHERE video_id=? AND object_path=?",
                    error == null ? "DONE" : "FAILED", error, id, path);
        }
        return complete;
    }

    private void insert(Report report) {
        if (reports.insert(report) != 1) {
            throw new BusinessException(INTERNAL_SERVER_ERROR, "DATABASE_ERROR", "报告写入失败");
        }
    }
}
