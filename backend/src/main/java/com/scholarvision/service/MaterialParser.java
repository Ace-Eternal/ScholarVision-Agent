package com.scholarvision.service;

import com.scholarvision.client.AsrClient;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.media.AudioExtractor;
import com.scholarvision.media.PdfTextExtractor;
import jakarta.annotation.PreDestroy;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.springframework.http.HttpStatus.*;

@Service
public class MaterialParser implements AutoCloseable {
    record Speech(double seconds, String transcript) {}
    record Parsed(Speech speech, String paper) {}

    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(4, 4, 0, MILLISECONDS,
            new ArrayBlockingQueue<>(4), Thread.ofPlatform().name("parse-", 1).factory(),
            new ThreadPoolExecutor.AbortPolicy());
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().name("asr-deadline").factory());
    private final AudioExtractor audio;
    private final PdfTextExtractor pdf;
    private final AsrClient asr;
    private final long asrTimeoutMs;
    private final long timeoutMs;

    public MaterialParser(AudioExtractor audio, PdfTextExtractor pdf, AsrClient asr,
                          @Value("${scholarvision.analysis.asr-timeout-ms:120000}") long asrTimeoutMs,
                          @Value("${scholarvision.analysis.parse-timeout-ms:180000}") long timeoutMs) {
        if (asrTimeoutMs <= 0 || timeoutMs <= 0) throw new IllegalArgumentException("解析时限必须为正数");
        this.audio = audio;
        this.pdf = pdf;
        this.asr = asr;
        this.asrTimeoutMs = asrTimeoutMs;
        this.timeoutMs = timeoutMs;
        timer.setRemoveOnCancelPolicy(true);
    }

    Parsed parse(Path video, Path wav, Path paper, Consumer<Runnable> counters, ReportTimings timings) {
        var speechTimes = new ReportTimings();
        var paperTimes = new ReportTimings();
        var speech = new FutureTask<>(() -> {
            double seconds = speechTimes.measure("audioExtractMs", () -> audio.extract(video, wav));
            String transcript = speechTimes.measure("asrMs", () -> transcribe(wav, counters));
            if (transcript == null || transcript.isBlank()) {
                throw new BusinessException(BAD_GATEWAY, "ASR_FAILED", "未获得有效转写");
            }
            return new Speech(seconds, transcript);
        });
        var text = new FutureTask<>(() -> paperTimes.measure("pdfExtractMs", () -> pdf.extract(paper)));
        try {
            var voice = CompletableFuture.supplyAsync(() -> run(speech), pool);
            var document = CompletableFuture.supplyAsync(() -> run(text), pool);
            return voice.thenCombine(document, Parsed::new).get(timeoutMs, MILLISECONDS);
        } catch (RejectedExecutionException ex) {
            throw new BusinessException(SERVICE_UNAVAILABLE, "PARSE_BUSY", "解析队列已满");
        } catch (TimeoutException ex) {
            String pending = !speech.isDone() && !text.isDone() ? "语音与 PDF" : !speech.isDone() ? "语音" : "PDF";
            throw failure(speech, text, new BusinessException(GATEWAY_TIMEOUT, "ANALYSIS_TIMEOUT", pending + "解析超时"));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(SERVICE_UNAVAILABLE, "ANALYSIS_INTERRUPTED", "材料解析已中断");
        } catch (ExecutionException ex) {
            throw failure(speech, text, ex.getCause());
        } finally {
            speech.cancel(true);
            text.cancel(true);
            // 取消可早于实际退出。等两个执行区都释放后，才允许总控关闭工作目录。
            synchronized (speech) {
                timings.merge(speechTimes);
            }
            synchronized (text) {
                timings.merge(paperTimes);
            }
        }
    }

    private String transcribe(Path wav, Consumer<Runnable> counters) {
        var call = new FutureTask<>(() -> asr.transcribe(wav));
        var deadline = timer.schedule(() -> call.cancel(true), asrTimeoutMs, MILLISECONDS);
        try {
            counters.accept(call);
            if (call.isCancelled()) {
                throw new BusinessException(GATEWAY_TIMEOUT, "ANALYSIS_TIMEOUT", "语音识别超时");
            }
            if (call.state() == Future.State.FAILED) throw propagate(call.exceptionNow());
            return call.resultNow();
        } finally {
            deadline.cancel(false);
        }
    }

    private static <T> T run(FutureTask<T> task) {
        // 已取消的排队任务即使稍后被调度，run 也不会再读取文件。
        synchronized (task) {
            task.run();
            if (task.isCancelled()) throw new CancellationException();
            if (task.state() == Future.State.FAILED) throw propagate(task.exceptionNow());
            return task.resultNow();
        }
    }

    // 汇合超时或双路失败时保留已知原因，不向接口暴露底层异常细节。
    private static RuntimeException failure(Future<?> speech, Future<?> paper, Throwable cause) {
        var result = propagate(cause);
        for (var branch : new Future<?>[]{speech, paper}) {
            if (branch.state() != Future.State.FAILED || branch.exceptionNow() == cause) continue;
            var other = branch.exceptionNow();
            if (result instanceof BusinessException primary && other instanceof BusinessException secondary) {
                var combined = new BusinessException(primary.status, primary.code,
                        primary.getMessage() + "；" + secondary.getMessage());
                combined.initCause(primary);
                result = combined;
            }
            result.addSuppressed(other);
        }
        return result;
    }

    private static RuntimeException propagate(Throwable cause) {
        if (cause instanceof RuntimeException ex) return ex;
        if (cause instanceof Error error) throw error;
        return new IllegalStateException(cause);
    }

    @PreDestroy
    @Override
    public void close() {
        pool.close();
        timer.close();
    }
}
