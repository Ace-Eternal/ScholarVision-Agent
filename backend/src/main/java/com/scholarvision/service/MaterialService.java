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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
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

    public record Card(String id, String fileName, long sizeBytes, LocalDateTime createdAt) {
        static Card from(Material item) {
            return new Card(item.id.toString(), item.fileName, item.sizeBytes, item.createdAt);
        }
    }
    public record Page(List<Card> items, boolean hasMore, String nextBefore) {}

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
        var filter = new QueryWrapper<T>().select("id", "file_name", "size_bytes", "created_at")
                .eq("user_id", user).lt(cursor != null, "id", cursor);
        if (!keyword.isEmpty()) {
            String literal = keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
            filter.apply("file_name LIKE {0} ESCAPE '!'", "%" + literal + "%");
        }
        // 多取的一条只用于判断还有下一页，游标取展示末项。
        var rows = mapper.selectList(filter.orderByDesc("id").last("LIMIT " + (limit + 1)));
        var items = rows.stream().limit(limit).map(Card::from).toList();
        boolean more = rows.size() > limit;
        return new Page(items, more, more ? items.getLast().id() : null);
    }

    Material owned(Kind kind, long user, long id) {
        Material item = kind == Kind.VIDEO
                ? videos.selectOne(new QueryWrapper<Material.Video>().eq("user_id", user).eq("id", id))
                : papers.selectOne(new QueryWrapper<Material.Paper>().eq("user_id", user).eq("id", id));
        if (item == null) throw new BusinessException(NOT_FOUND, "MATERIAL_NOT_FOUND", "未找到指定资料");
        return item;
    }

    public Card upload(Kind kind, MultipartFile file, long user) {
        kind.validate(file);
        boolean video = kind == Kind.VIDEO;
        Path dir = storage.save(video ? file : null, video ? null : file, user);
        Path path = dir.resolve(video ? "video.mp4" : "paper.pdf");
        Original original;
        try {
            if (video) audio.inspect(path);
            else pdf.extract(path);
            original = describe(file.getOriginalFilename(), path);
        } catch (RuntimeException ex) {
            storage.discard(dir);
            throw ex;
        }
        // 提交结果未知时不删除原件，避免已提交的引用失效。
        Material saved = transactions.execute(status -> register(kind, user, original));
        if (!saved.filePath.equals(original.relative)) storage.discard(dir);
        return Card.from(saved);
    }

    private record Original(String name, String relative, long size, byte[] digest) {}

    private Original describe(String name, Path path) {
        try (var stream = Files.newInputStream(path)) {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            int length;
            while ((length = stream.read(buffer)) != -1) digest.update(buffer, 0, length);
            return new Original(name, storage.relative(path), Files.size(path), digest.digest());
        } catch (IOException | NoSuchAlgorithmException ex) {
            throw new BusinessException(INTERNAL_SERVER_ERROR, "MATERIAL_READ_FAILED", "读取资料原件失败");
        }
    }

    private Material register(Kind kind, long user, Original original) {
        // 表名仅由枚举决定。唯一键冲突时保留首个文件名和路径，当前读获取并发提交的资料。
        jdbc.update("INSERT INTO " + kind.table + " (user_id,file_name,file_path,size_bytes,sha256,created_at) "
                        + "VALUES (?,?,?,?,?,CURRENT_TIMESTAMP) ON DUPLICATE KEY UPDATE id=id",
                user, original.name, original.relative, original.size, original.digest);
        return kind == Kind.VIDEO ? byDigest(videos, user, original.digest) : byDigest(papers, user, original.digest);
    }

    private <T extends Material> T byDigest(BaseMapper<T> mapper, long user, byte[] digest) {
        return mapper.selectOne(new QueryWrapper<T>().eq("user_id", user).eq("sha256", digest).last("FOR UPDATE"));
    }

    void saveReport(Report report, Path video, Path paper) {
        if (report.videoId != null) {
            insert(report);
            return;
        }
        Original mp4 = describe(report.videoName, video);
        Original pdfFile = describe(report.paperName, paper);
        // 文件处理和模型调用均在事务外。资料引用与报告同步提交，提交后才可删除重复副本。
        transactions.executeWithoutResult(status -> {
            Material v = register(Kind.VIDEO, report.userId, mp4);
            Material p = register(Kind.PAPER, report.userId, pdfFile);
            report.videoId = v.id;
            report.videoPath = v.filePath;
            report.paperId = p.id;
            report.paperPath = p.filePath;
            insert(report);
        });
        if (!mp4.relative.equals(report.videoPath)) storage.discardCopy(video);
        if (!pdfFile.relative.equals(report.paperPath)) storage.discardCopy(paper);
    }

    private void insert(Report report) {
        if (reports.insert(report) != 1) {
            throw new BusinessException(INTERNAL_SERVER_ERROR, "DATABASE_ERROR", "报告写入失败");
        }
    }
}
