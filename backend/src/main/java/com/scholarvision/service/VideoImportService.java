package com.scholarvision.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.storage.FileStorageService;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import static org.springframework.http.HttpStatus.*;

@Service
public class VideoImportService {
    private final FileStorageService storage;
    private final MaterialService materials;
    private final UploadSlots slots;
    private final ObjectMapper json;
    private final String origin;
    private final String executable;
    private final int timeout;

    public VideoImportService(FileStorageService storage, MaterialService materials, UploadSlots slots,
                              ObjectMapper json, @Value("${scholarvision.import.origin:}") String origin,
                              @Value("${scholarvision.import.executable:yt-dlp}") String executable,
                              @Value("${scholarvision.import.seconds:60}") int timeout) {
        this.storage = storage;
        this.materials = materials;
        this.slots = slots;
        this.json = json;
        this.origin = origin;
        this.executable = executable;
        this.timeout = timeout;
    }

    public MaterialService.Card importVideo(long user, String url) {
        validate(url);
        try (var permit = slots.acquire(user, true); var work = storage.begin(user)) {
            Path video = work.video();
            download(url, video);
            var hash = MessageDigest.getInstance("SHA-256");
            try (var input = new DigestInputStream(Files.newInputStream(video), hash)) {
                input.transferTo(java.io.OutputStream.nullOutputStream());
            }
            return materials.saveVideo(work, user, null, "导入视频.mp4", hash.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        } catch (IOException ex) {
            throw new BusinessException(INTERNAL_SERVER_ERROR, "IMPORT_IO", "无法读写视频临时文件");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(SERVICE_UNAVAILABLE, "IMPORT_INTERRUPTED", "导入已中断");
        }
    }

    private void validate(String url) {
        if (origin.isBlank()) throw new BusinessException(SERVICE_UNAVAILABLE, "IMPORT_DISABLED", "未配置授权视频来源");
        if (url == null || url.length() > 4096) throw invalid();
        try {
            URI uri = new URI(url);
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null
                    || !origin.equals(uri.getScheme() + "://" + uri.getRawAuthority())
                    || !("https".equals(uri.getScheme()) || ("http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost())))
                    || !uri.getPath().toLowerCase(java.util.Locale.ROOT).endsWith(".mp4")) throw invalid();
        } catch (URISyntaxException ex) {
            throw invalid();
        }
    }

    private BusinessException invalid() {
        return new BusinessException(BAD_REQUEST, "INVALID_VIDEO_URL", "请提供允许来源的 MP4 直链");
    }

    private void download(String url, Path video) throws IOException, InterruptedException {
        long limit = MaterialService.Kind.VIDEO.maxMiB * 1024L * 1024;
        // 仅下载已检查的直链，跳过网页提取。链接只写入请求私有目录。
        Path info = video.resolveSibling("source.json");
        json.writeValue(info.toFile(), Map.of("id", "video", "title", "video", "url", url, "ext", "mp4"));
        var builder = new ProcessBuilder(executable, "--ignore-config", "--no-plugin-dirs", "--no-cache-dir",
                "--load-info-json", "source.json", "--no-playlist", "--no-progress", "--retries", "0",
                "--fixup", "never", "--downloader", "curl", "--downloader-args",
                "curl:--globoff --max-redirs 0 --max-filesize " + limit, "-o", "video.mp4")
                .directory(video.getParent().toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        Process process;
        try {
            process = builder.start();
        } catch (IOException ex) {
            throw new BusinessException(SERVICE_UNAVAILABLE, "DOWNLOADER_MISSING", "无法启动 yt-dlp，请检查下载工具");
        }
        try {
            if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
                throw new BusinessException(GATEWAY_TIMEOUT, "DOWNLOAD_TIMEOUT", "视频下载超时");
            }
            if (process.exitValue() != 0 || !Files.isRegularFile(video) || Files.size(video) == 0) {
                throw new BusinessException(BAD_GATEWAY, "DOWNLOAD_FAILED", "下载失败，请检查链接、授权和 50 MiB 大小限制");
            }
            if (Files.size(video) > limit) throw new BusinessException(PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", "视频超过 50 MiB");
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly().waitFor();
            }
        }
    }
}
