package com.scholarvision.storage;

import com.scholarvision.exception.BusinessException;
import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.UploadObjectArgs;
import io.minio.errors.ErrorResponseException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.FileSystemUtils;
import org.springframework.web.multipart.MultipartFile;
import static org.springframework.http.HttpStatus.*;

@Service
public class FileStorageService {
    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);
    private final Path root;
    private final MinioClient client;
    private final String bucket;
    private final String prefix;
    private final boolean remote;

    public FileStorageService(String storage) {
        this(storage, "local", "", "", "", "");
    }

    @Autowired
    public FileStorageService(@Value("${scholarvision.storage}") String storage,
                              @Value("${scholarvision.backend:local}") String backend,
                              @Value("${scholarvision.minio.endpoint:}") String endpoint,
                              @Value("${scholarvision.minio.bucket:}") String bucket,
                              @Value("${scholarvision.minio.access-key:}") String access,
                              @Value("${scholarvision.minio.secret-key:}") String secret) {
        root = Path.of(storage).toAbsolutePath().normalize();
        remote = switch (backend) {
            case "local" -> false;
            case "minio" -> true;
            default -> throw new IllegalArgumentException("未知存储后端");
        };
        this.bucket = bucket;
        prefix = "minio://" + bucket + "/";
        if (remote || !endpoint.isBlank()) {
            if (bucket.isBlank() || access.isBlank() || secret.isBlank() || endpoint.isBlank()) {
                throw new IllegalArgumentException("请配置 MinIO 端点、桶和凭据");
            }
            client = MinioClient.builder().endpoint(endpoint).credentials(access, secret).build();
            client.setTimeout(3000, 30000, 30000);
        } else {
            client = null;
        }
    }

    public record Original(String name, String reference, long size, byte[] digest, Path path) {}

    public boolean supportsChunks() {
        return remote;
    }

    public void requireMinio() {
        if (!remote) throw new BusinessException(SERVICE_UNAVAILABLE, "STORAGE_UNAVAILABLE",
                "分片上传需要配置 MinIO");
    }

    public boolean hasPart(String key, long size) {
        requireMinio();
        try {
            long actual = client.statObject(StatObjectArgs.builder().bucket(bucket).object(key).build()).size();
            if (actual == size) return true;
            removePart(key);
            return false;
        } catch (ErrorResponseException ex) {
            if ("NoSuchKey".equals(ex.errorResponse().code())) return false;
            throw unavailable(key, ex);
        } catch (Exception ex) {
            throw unavailable(key, ex);
        }
    }

    public InputStream openPart(String key) {
        requireMinio();
        try {
            return client.getObject(GetObjectArgs.builder().bucket(bucket).object(key).build());
        } catch (Exception ex) {
            throw unavailable(key, ex);
        }
    }

    public void removePart(String key) {
        requireMinio();
        try {
            client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(key).build());
        } catch (Exception ex) {
            throw unavailable(key, ex);
        }
    }

    private String mediaKey(long user, String ref) {
        String key = ref.startsWith(prefix) ? ref.substring(prefix.length()) : ref;
        if (!key.startsWith("users/" + user + "/") || key.contains("..") || key.contains("\\")
                || !(key.endsWith(".mp4") || key.endsWith(".jpg"))) throw missing();
        if (ref.startsWith(prefix) && client == null) throw unavailable(key, null);
        return key;
    }

    public InputStream open(long user, String ref, long offset, Long length) throws IOException {
        String key = mediaKey(user, ref);
        if (!ref.startsWith(prefix)) {
            var channel = Files.newByteChannel(root.resolve(key));
            try {
                return java.nio.channels.Channels.newInputStream(channel.position(offset));
            } catch (IOException ex) {
                channel.close();
                throw ex;
            }
        }
        var request = GetObjectArgs.builder().bucket(bucket).object(key);
        if (length != null) request.offset(offset).length(length);
        try {
            return client.getObject(request.build());
        } catch (Exception ex) {
            throw unavailable(key, ex);
        }
    }

    public void remove(long user, String ref) throws IOException {
        String key = mediaKey(user, ref);
        if (!ref.startsWith(prefix)) {
            Files.deleteIfExists(root.resolve(key));
            return;
        }
        try {
            client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(key).build());
        } catch (Exception ex) {
            throw unavailable(key, ex);
        }
    }

    public Work begin(long user) {
        try {
            Path temp = Files.createDirectories(root.resolve("tmp"));
            return new Work(user, Files.createTempDirectory(temp, "analysis-"));
        } catch (IOException ex) {
            throw localFailure(ex);
        }
    }

    // 一个请求只跟踪自己创建的键。旧记录和复用的原件绝不进入清理清单。
    public final class Work implements AutoCloseable {
        private final String owner;
        private final Path dir;
        private final Set<String> created = new HashSet<>();
        private final Set<String> adopted = new HashSet<>();
        private boolean enlisted;

        private Work(long user, Path dir) {
            this.owner = "users/" + user + "/";
            this.dir = dir;
        }

        public Path wav() {
            return dir.resolve("audio.wav");
        }

        public Path mp3() {
            return dir.resolve("audio.mp3");
        }

        public Path cover() {
            return dir.resolve("cover.jpg");
        }

        public String saveCover() throws IOException {
            String key = owner + "covers/" + UUID.randomUUID() + ".jpg";
            if (!remote) {
                Files.createDirectories(root.resolve(key).getParent());
                Files.move(cover(), root.resolve(key));
                created.add(key);
                return key;
            }
            created.add(prefix + key);
            try {
                client.uploadObject(UploadObjectArgs.builder().bucket(bucket).object(key)
                        .contentType("image/jpeg").filename(cover().toString()).build());
                return prefix + key;
            } catch (Exception ex) {
                throw unavailable(key, ex);
            }
        }

        public Path video() {
            return dir.resolve("video.mp4");
        }

        public String savePart(String upload, int index) {
            requireMinio();
            String key = owner + "uploads/" + upload + "/" + index + "/" + UUID.randomUUID();
            created.add(prefix + key);
            try {
                client.uploadObject(UploadObjectArgs.builder().bucket(bucket).object(key)
                        .filename(video().toString()).contentType("application/octet-stream").build());
                return key;
            } catch (Exception ex) {
                throw unavailable(key, ex);
            }
        }

        public void adoptPart(String key) {
            adopt(prefix + key);
        }

        public Original write(MultipartFile file, boolean video) {
            Path path = dir.resolve(video ? "video.mp4" : "paper.pdf");
            try {
                var digest = MessageDigest.getInstance("SHA-256");
                try (var input = new DigestInputStream(file.getInputStream(), digest)) {
                    Files.copy(input, path);
                }
                return publish(file.getOriginalFilename(), video, digest.digest());
            } catch (IOException ex) {
                throw localFailure(ex);
            } catch (NoSuchAlgorithmException ex) {
                throw new IllegalStateException(ex);
            }
        }

        public Original publish(String name, boolean video, byte[] digest) {
            String key = owner + (video ? "videos/" : "papers/") + UUID.randomUUID() + (video ? ".mp4" : ".pdf");
            String ref = remote ? prefix + key : key;
            Path path = dir.resolve(video ? "video.mp4" : "paper.pdf");
            try {
                long size = Files.size(path);
                if (remote) {
                    created.add(ref);
                    // 从暂存文件流式上传，限定大小内只发一次 PUT，避免整段视频驻留堆内存。
                    try {
                        client.uploadObject(UploadObjectArgs.builder().bucket(bucket).object(key)
                                .contentType(video ? "video/mp4" : "application/pdf")
                                .filename(path.toString(), Math.max(size, 5L * 1024 * 1024)).build());
                    } catch (Exception ex) {
                        throw unavailable(key, ex);
                    }
                } else {
                    Path target = root.resolve(key);
                    Files.createDirectories(target.getParent());
                    path = Files.move(path, target);
                    created.add(ref);
                }
                return new Original(name, ref, size, digest, path);
            } catch (IOException ex) {
                throw localFailure(ex);
            }
        }

        public Path read(String ref, boolean video) {
            if (ref.startsWith(owner) && !ref.contains("..") && !ref.contains("\\")) {
                Path path = root.resolve(ref).normalize();
                if (Files.isRegularFile(path)) return path;
                throw missing();
            }
            if (!ref.startsWith("minio://")) throw missing();
            if (client == null) throw unavailable(ref, null);
            String start = prefix + owner + (video ? "videos/" : "papers/");
            if (!ref.startsWith(start) || !ref.substring(start.length()).matches(
                    "[0-9a-f-]{36}" + (video ? "[.]mp4" : "[.]pdf"))) throw missing();
            String key = ref.substring(prefix.length());
            Path path = dir.resolve(video ? "video.mp4" : "paper.pdf");
            try (var input = client.getObject(GetObjectArgs.builder().bucket(bucket).object(key).build())) {
                Files.copy(input, path);
                return path;
            } catch (ErrorResponseException ex) {
                if ("NoSuchKey".equals(ex.errorResponse().code())) throw missing();
                throw unavailable(key, ex);
            } catch (Exception ex) {
                throw unavailable(key, ex);
            }
        }

        public void adopt(String ref) {
            adopted.add(ref);
        }

        // 注册后由事务管理器决定清理时机，提交回执丢失时保留全部候选。
        public void enlist() {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_UNKNOWN) {
                        log.warn("事务结果未知，待核对 {} {}", dir, created);
                        return;
                    }
                    if (status == STATUS_COMMITTED) created.removeAll(adopted);
                    cleanup();
                }
            });
            enlisted = true;
        }

        private void cleanup() {
            for (String ref : created) {
                try {
                    if (ref.startsWith(prefix)) {
                        client.removeObject(RemoveObjectArgs.builder().bucket(bucket)
                                .object(ref.substring(prefix.length())).build());
                    } else {
                        Files.deleteIfExists(root.resolve(ref));
                    }
                } catch (Exception ex) {
                    log.warn("待核对未清理的原件 {} {}", dir, ref, ex);
                }
            }
        }

        @Override
        public void close() {
            if (!enlisted) cleanup();
            try {
                FileSystemUtils.deleteRecursively(dir);
            } catch (IOException ex) {
                log.warn("未能清理临时目录 {}", dir, ex);
            }
        }
    }

    private BusinessException missing() {
        return new BusinessException(INTERNAL_SERVER_ERROR, "MATERIAL_MISSING", "资料原件不可用");
    }

    private BusinessException unavailable(String key, Exception ex) {
        log.warn("原件存储暂不可用 {}", key, ex);
        return new BusinessException(SERVICE_UNAVAILABLE, "STORAGE_UNAVAILABLE", "原件存储暂不可用，请稍后重试");
    }

    private BusinessException localFailure(IOException ex) {
        log.error("本地文件操作失败", ex);
        return new BusinessException(INTERNAL_SERVER_ERROR, "FILE_STORAGE_FAILED", "无法保存上传文件");
    }
}
