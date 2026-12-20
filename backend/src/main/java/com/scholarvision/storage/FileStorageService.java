package com.scholarvision.storage;

import com.scholarvision.exception.BusinessException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;
import org.springframework.web.multipart.MultipartFile;
import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;

@Service
public class FileStorageService {
    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);
    private final Path root;

    public FileStorageService(@Value("${scholarvision.storage}") String storage) {
        root = Path.of(storage).toAbsolutePath().normalize();
    }

    public Path save(MultipartFile video, MultipartFile paper, long userId) {
        Path day = root.resolve("users").resolve(Long.toString(userId))
                .resolve(LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE));
        Path dir = day.resolve(UUID.randomUUID().toString());
        boolean created = false;
        try {
            Files.createDirectories(day);
            Files.createDirectory(dir);
            created = true;
            video.transferTo(dir.resolve("video.mp4"));
            paper.transferTo(dir.resolve("paper.pdf"));
            return dir;
        } catch (IOException | RuntimeException ex) {
            if (created) discard(dir);
            log.error("原件保存失败 {}", dir, ex);
            throw new BusinessException(INTERNAL_SERVER_ERROR, "FILE_STORAGE_FAILED", "无法保存上传文件");
        }
    }

    public String relative(Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    public void discard(Path dir) {
        try {
            FileSystemUtils.deleteRecursively(dir);
        } catch (IOException ex) {
            log.warn("未能清理失败请求目录 {}", dir, ex);
        }
    }
}
