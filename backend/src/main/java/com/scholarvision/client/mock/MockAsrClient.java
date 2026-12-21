package com.scholarvision.client.mock;

import com.scholarvision.client.AsrClient;
import com.scholarvision.client.ModelCalls;
import com.scholarvision.exception.BusinessException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.springframework.http.HttpStatus.*;

@Component
public class MockAsrClient implements AsrClient {
    // 只匹配验收视频提取出的 PCM，忽略 WAV 头中的编码器版本信息
    private static final Set<String> SAMPLE_HASHES = Set.of(
            "2b878c78f1997962733f5851695d7d7bb567833326211d98fba933ae4192819f",
            // macOS arm64，FFmpeg 9.0.2
            "0826aca33df819a027aaa265db5c0518135294bf76bc9e71a7c4d2740e0cd282");
    private final ModelCalls calls;
    private final MockScenario.Behavior behavior;
    private final String transcript;

    public MockAsrClient(ModelCalls calls, @Value("${scholarvision.mock.fail-asr:false}") boolean fail,
                         @Value("${scholarvision.mock.asr.scenario:NORMAL}") MockScenario scenario,
                         @Value("${scholarvision.mock.asr.delay-ms:0}") long delayMs)
            throws IOException {
        this.calls = calls;
        behavior = new MockScenario.Behavior(fail ? MockScenario.ALWAYS_FAIL : scenario, delayMs);
        transcript = new ClassPathResource("mock/report.txt").getContentAsString(UTF_8).strip();
    }

    @Override
    public String transcribe(Path audio) {
        ModelCalls.current(calls).recordAsr();
        if (behavior.emptyOrThrow("ASR_FAILED", "模拟语音识别失败")) return "";
        try (var input = AudioSystem.getAudioInputStream(audio.toFile())) {
            var hash = MessageDigest.getInstance("SHA-256");
            new DigestInputStream(input, hash).transferTo(OutputStream.nullOutputStream());
            if (!SAMPLE_HASHES.contains(HexFormat.of().formatHex(hash.digest()))) {
                throw new BusinessException(UNPROCESSABLE_ENTITY, "MOCK_AUDIO_UNKNOWN",
                        "当前音轨没有匹配的模拟稿，请使用 fixtures/v0.1/report.mp4");
            }
            return transcript;
        } catch (IOException | UnsupportedAudioFileException | NoSuchAlgorithmException ex) {
            throw new BusinessException(BAD_GATEWAY, "ASR_FAILED", "模拟服务无法读取音频");
        }
    }
}
