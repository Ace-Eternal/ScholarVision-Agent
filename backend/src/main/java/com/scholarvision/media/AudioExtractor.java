package com.scholarvision.media;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scholarvision.exception.BusinessException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import org.springframework.stereotype.Component;
import static org.springframework.http.HttpStatus.*;

@Component
public class AudioExtractor {
    private final ObjectMapper json;

    public AudioExtractor(ObjectMapper json) {
        this.json = json;
    }

    public record Info(long durationMs, boolean hasAudio) {}

    public Info inspect(Path video) {
        try {
            JsonNode info = json.readTree(run(10, "ffprobe", "-v", "error", "-show_entries",
                    "format=format_name,duration:format_tags=major_brand:stream=codec_type:stream_disposition=attached_pic",
                    "-of", "json", video.toString()));
            return validate(info);
        } catch (IOException ex) {
            throw new BusinessException(INTERNAL_SERVER_ERROR, "AUDIO_EXTRACT_FAILED", "请检查 ffprobe");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(SERVICE_UNAVAILABLE, "ANALYSIS_INTERRUPTED", "视频检查已中断");
        }
    }

    public double extract(Path video, Path audio) {
        if (!inspect(video).hasAudio()) throw noAudio();
        try {
            run(30, "ffmpeg", "-nostdin", "-v", "error", "-xerror", "-i", video.toString(),
                    "-map", "0:a:0", "-vn", "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", audio.toString());
            var format = AudioSystem.getAudioFileFormat(audio.toFile());
            if (format.getFrameLength() <= 0) throw noAudio();
            return format.getFrameLength() / 16000.0;
        } catch (IOException | UnsupportedAudioFileException ex) {
            throw new BusinessException(INTERNAL_SERVER_ERROR, "AUDIO_EXTRACT_FAILED", "请检查 FFmpeg、ffprobe 及音频输出目录");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(SERVICE_UNAVAILABLE, "ANALYSIS_INTERRUPTED", "音频处理已中断");
        }
    }

    public void cover(Path video, Path output, Info info) throws IOException, InterruptedException {
        double time = info.durationMs() <= 1000 ? info.durationMs() / 2000.0 : 1;
        run(10, "ffmpeg", "-nostdin", "-v", "error", "-ss", Double.toString(time), "-i", video.toString(),
                "-map", "0:V:0", "-frames:v", "1", "-vf", "scale=min(640\\,iw):-2", output.toString());
        if (Files.size(output) == 0) throw invalidVideo();
    }

    public void export(Path video, Path output) throws IOException, InterruptedException {
        if (!inspect(video).hasAudio()) throw noAudio();
        run(60, "ffmpeg", "-nostdin", "-v", "error", "-xerror", "-i", video.toString(),
                "-map", "0:a:0", "-vn", "-c:a", "libmp3lame", "-b:a", "128k", output.toString());
        if (Files.size(output) == 0) throw noAudio();
    }

    private Info validate(JsonNode info) {
        var format = info.path("format");
        boolean video = false;
        boolean audio = false;
        for (var stream : info.path("streams")) {
            String type = stream.path("codec_type").asText();
            video |= type.equals("video") && stream.at("/disposition/attached_pic").asInt() == 0;
            audio |= type.equals("audio");
        }
        double duration = format.path("duration").asDouble();
        if (!video || !format.path("format_name").asText().contains("mp4")
                || !format.at("/tags/major_brand").asText().matches("(?i)(iso.|mp4.|avc1|dash|M4V |MSNV|F4V )")
                || !Double.isFinite(duration) || duration <= 0) {
            throw invalidVideo();
        }
        if (duration > 300) throw new BusinessException(UNPROCESSABLE_ENTITY, "VIDEO_TOO_LONG", "视频不能超过 5 分钟");
        return new Info(Math.round(duration * 1000), audio);
    }

    private BusinessException noAudio() {
        return new BusinessException(UNPROCESSABLE_ENTITY, "VIDEO_NO_AUDIO", "视频中未检测到可用音轨");
    }

    private BusinessException invalidVideo() {
        return new BusinessException(UNPROCESSABLE_ENTITY, "VIDEO_INVALID", "请上传可读取的 MP4 视频");
    }

    private byte[] run(int seconds, String... command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        // 并行读取探测结果，避免子进程写满管道而阻塞
        var output = new java.io.ByteArrayOutputStream();
        Thread reader = Thread.startVirtualThread(() -> {
            try (var stream = process.getInputStream()) {
                stream.transferTo(output);
            } catch (IOException ignored) {
                // 超时终止进程时管道会关闭
            }
        });
        try {
            if (!process.waitFor(seconds, TimeUnit.SECONDS)) {
                throw new BusinessException(GATEWAY_TIMEOUT, "ANALYSIS_TIMEOUT", "媒体处理超时");
            }
            reader.join();
            if (process.exitValue() != 0) {
                if (command[0].equals("ffprobe")) throw invalidVideo();
                throw new BusinessException(UNPROCESSABLE_ENTITY, "MEDIA_DECODE_FAILED", "无法解码媒体文件");
            }
            return output.toByteArray();
        } finally {
            if (process.isAlive()) process.destroyForcibly().onExit().join();
        }
    }
}
