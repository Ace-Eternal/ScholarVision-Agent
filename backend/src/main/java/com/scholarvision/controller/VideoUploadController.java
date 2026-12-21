package com.scholarvision.controller;

import com.scholarvision.service.MaterialService;
import com.scholarvision.service.VideoUploadService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.security.Principal;
import java.util.List;
import org.springframework.web.bind.annotation.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/videos/uploads")
public class VideoUploadController {
    private final VideoUploadService uploads;

    public VideoUploadController(VideoUploadService uploads) {
        this.uploads = uploads;
    }

    @PostMapping
    @ResponseStatus(CREATED)
    public VideoUploadService.Task create(Principal principal, @RequestBody VideoUploadService.Init init) {
        return uploads.create(Long.parseLong(principal.getName()), init);
    }

    @GetMapping("/{id}")
    public VideoUploadService.Task status(Principal principal, @PathVariable String id) {
        return uploads.status(Long.parseLong(principal.getName()), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(NO_CONTENT)
    public void abandon(Principal principal, @PathVariable String id) {
        uploads.abandon(Long.parseLong(principal.getName()), id);
    }

    @PutMapping(value = "/{id}/parts/{index}", consumes = "application/octet-stream")
    public VideoUploadService.Receipt part(Principal principal, @PathVariable String id, @PathVariable int index,
                                         HttpServletRequest request) throws IOException {
        return uploads.part(Long.parseLong(principal.getName()), id, index, request.getContentLengthLong(),
                request.getHeader("X-Chunk-SHA256"), request.getInputStream());
    }

    @PostMapping("/{id}/complete")
    @ResponseStatus(CREATED)
    public MaterialService.Card complete(Principal principal, @PathVariable String id) throws IOException {
        return uploads.complete(Long.parseLong(principal.getName()), id);
    }

    record Incomplete(String code, String message, List<Integer> missingParts) {}

    @ExceptionHandler({org.redisson.client.RedisException.class,
            org.springframework.data.redis.RedisConnectionFailureException.class})
    @ResponseStatus(SERVICE_UNAVAILABLE)
    Incomplete unavailable() {
        return new Incomplete("UPLOAD_UNAVAILABLE", "上传服务暂不可用，请稍后重试", List.of());
    }

    @ExceptionHandler(VideoUploadService.MissingParts.class)
    @ResponseStatus(CONFLICT)
    Incomplete missing(VideoUploadService.MissingParts error) {
        return new Incomplete("PARTS_INCOMPLETE", "视频分片尚未上传完整", error.indices);
    }
}
