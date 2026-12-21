package com.scholarvision.controller;

import com.scholarvision.auth.SessionStore;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.media.AudioExtractor;
import com.scholarvision.service.MaterialService;
import com.scholarvision.storage.FileStorageService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.Principal;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpRange;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/videos/{id}")
public class VideoController {
    private final MaterialService materials;
    private final SessionStore sessions;
    private final FileStorageService storage;
    private final AudioExtractor audio;

    public VideoController(MaterialService materials, SessionStore sessions, FileStorageService storage,
                           AudioExtractor audio) {
        this.materials = materials;
        this.sessions = sessions;
        this.storage = storage;
        this.audio = audio;
    }

    public record Ticket(String url, int expiresIn) {}
    public record Deletion(boolean cleaned) {}

    @PostMapping("/tickets")
    public Ticket ticket(@PathVariable long id, Principal principal, @RequestParam String purpose,
                         @RequestHeader("Authorization") String header) {
        var video = materials.video(Long.parseLong(principal.getName()), id);
        if (!purpose.equals("stream") && !purpose.equals("audio")) {
            throw new BusinessException(BAD_REQUEST, "INVALID_PURPOSE", "媒体用途无效");
        }
        if (purpose.equals("audio") && Boolean.FALSE.equals(video.hasAudio)) {
            throw new BusinessException(UNPROCESSABLE_ENTITY, "VIDEO_NO_AUDIO", "该视频不包含音轨，无法导出音频");
        }
        String path = "/api/videos/" + id + "/" + purpose;
        return new Ticket(path + "?ticket=" + sessions.ticket(header.substring(7), path), 600);
    }

    @GetMapping("/cover")
    public void cover(@PathVariable long id, Principal principal, HttpServletResponse response) throws IOException {
        long user = Long.parseLong(principal.getName());
        String path = materials.video(user, id).coverPath;
        if (path == null) throw new BusinessException(NOT_FOUND, "NO_COVER", "暂无封面");
        try (var input = storage.open(user, path, 0, null)) {
            response.setContentType("image/jpeg");
            input.transferTo(response.getOutputStream());
        }
    }

    @GetMapping("/stream")
    public void stream(@PathVariable long id, Principal principal, HttpServletResponse response,
                       @RequestHeader(value = "Range", required = false) String range) throws IOException {
        long user = Long.parseLong(principal.getName());
        var video = materials.video(user, id);
        long size = video.sizeBytes;
        long start = 0;
        long end = size - 1;
        response.setHeader("Accept-Ranges", "bytes");
        if (range != null) {
            try {
                var ranges = HttpRange.parseRanges(range);
                if (ranges.size() != 1) throw new IllegalArgumentException();
                start = ranges.getFirst().getRangeStart(size);
                end = ranges.getFirst().getRangeEnd(size);
                if (start > end) throw new IllegalArgumentException();
            } catch (IllegalArgumentException ex) {
                response.setStatus(416);
                response.setHeader("Content-Range", "bytes */" + size);
                return;
            }
        }
        long length = end - start + 1;
        try (var input = storage.open(user, video.filePath, start, length)) {
            if (range != null) {
                response.setStatus(206);
                response.setHeader("Content-Range", "bytes " + start + "-" + end + "/" + size);
            }
            response.setContentType("video/mp4");
            response.setContentLengthLong(length);
            response.setHeader("Cache-Control", "private, no-store");
            StreamUtils.copyRange(input, response.getOutputStream(), 0, length - 1);
        }
    }

    @GetMapping("/audio")
    public void audio(@PathVariable long id, Principal principal, HttpServletResponse response)
            throws IOException, InterruptedException {
        long user = Long.parseLong(principal.getName());
        var video = materials.video(user, id);
        try (var work = storage.begin(user)) {
            audio.export(work.read(video.filePath, true), work.mp3());
            materials.video(user, id);
            String name = video.fileName.replaceFirst("(?i)[.]mp4$", "").replaceAll("[\\p{Cntrl}/\\\\]", "_") + ".mp3";
            response.setHeader("Content-Disposition", ContentDisposition.attachment()
                    .filename(name, StandardCharsets.UTF_8).build().toString());
            response.setContentType("audio/mpeg");
            response.setContentLengthLong(Files.size(work.mp3()));
            Files.copy(work.mp3(), response.getOutputStream());
        }
    }

    @DeleteMapping
    public Deletion delete(@PathVariable long id, Principal principal) {
        return new Deletion(materials.deleteVideo(Long.parseLong(principal.getName()), id));
    }
}
