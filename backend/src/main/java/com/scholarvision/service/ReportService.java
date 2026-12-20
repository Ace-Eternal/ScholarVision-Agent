package com.scholarvision.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.scholarvision.entity.Report;
import com.scholarvision.mapper.ReportMapper;
import com.scholarvision.vo.ReportListVO;
import com.scholarvision.vo.ReportDetailVO;
import java.time.LocalDateTime;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.dao.DataAccessException;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.storage.FileStorageService;
import com.scholarvision.media.AudioExtractor;
import com.scholarvision.media.PdfTextExtractor;
import com.scholarvision.client.AsrClient;
import com.scholarvision.client.LlmClient;
import com.scholarvision.client.ModelCalls;
import org.springframework.web.multipart.MultipartFile;
import java.util.Locale;
import static org.springframework.http.HttpStatus.*;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ReportService {
    private final ReportMapper mapper;

    private final FileStorageService storage;
    private final AudioExtractor audio;
    private final PdfTextExtractor pdf;

    private final AsrClient asr;
    private final LlmClient llm;
    private final ModelCalls calls;
    private final ReportTimings timings;

    public ReportService(ReportMapper mapper, FileStorageService storage, AudioExtractor audio, PdfTextExtractor pdf,
                         AsrClient asr, LlmClient llm, ModelCalls calls, ReportTimings timings) {
        this.mapper = mapper;
        this.storage = storage;
        this.audio = audio;
        this.pdf = pdf;
        this.asr = asr;
        this.llm = llm;
        this.calls = calls;
        this.timings = timings;
    }

    public ReportDetailVO createReport(MultipartFile video, MultipartFile paper, String question, long userId) {
        return timings.measure("serviceMs", () -> generate(video, paper, question.strip(), userId));
    }

    private ReportDetailVO generate(MultipartFile video, MultipartFile paper, String question, long userId) {
        if (question.isEmpty() || question.length() > 500) {
            throw new BusinessException(BAD_REQUEST, "INVALID_QUESTION", "请填写 1 到 500 个字符的问题");
        }
        validate(video, ".mp4", 50);
        validate(paper, ".pdf", 10);
        var dir = timings.measure("storageMs", () -> storage.save(video, paper, userId));
        try {
            var mp4 = dir.resolve("video.mp4");
            var wav = dir.resolve("audio.wav");
            var document = dir.resolve("paper.pdf");
            double seconds = timings.measure("audioExtractMs", () -> audio.extract(mp4, wav));
            String transcript = timings.measure("asrMs", () -> asr.transcribe(wav));
            if (transcript == null || transcript.isBlank()) {
                throw new BusinessException(BAD_GATEWAY, "ASR_FAILED", "未获得有效转写");
            }
            String text = timings.measure("pdfExtractMs", () -> pdf.extract(document));
            if (transcript.length() + text.length() > 20000) {
                throw new BusinessException(UNPROCESSABLE_ENTITY, "MATERIAL_TOO_LONG", "转写和论文合计超过 20000 字符");
            }
            String prompt = timings.measure("promptBuildMs", () -> ReportPrompt.build(transcript, text, question));
            String answer = timings.measure("llmMs", () -> llm.generate(prompt));
            if (answer == null || answer.isBlank()) {
                throw new BusinessException(BAD_GATEWAY, "LLM_FAILED", "未获得有效回答");
            }
            Report report = new Report();
            report.userId = userId;
            report.question = question;
            report.videoName = video.getOriginalFilename();
            report.paperName = paper.getOriginalFilename();
            report.videoPath = storage.relative(mp4);
            report.paperPath = storage.relative(document);
            report.audioPath = storage.relative(wav);
            report.transcript = transcript;
            report.paperText = text;
            report.answer = answer;
            report.analysisMode = "MOCK";
            report.createdAt = LocalDateTime.now().withNano(0);
            if (timings.measure("dbInsertMs", () -> mapper.insert(report)) != 1) {
                throw new BusinessException(INTERNAL_SERVER_ERROR, "DATABASE_ERROR", "报告写入失败");
            }
            return ReportDetailVO.from(report, seconds, prompt, calls.snapshot());
        } catch (DataAccessException ex) {
            // 只有明确未写入时才清理原件，连接中途断开时提交状态可能未知
            if (ex instanceof DataIntegrityViolationException || ex instanceof CannotGetJdbcConnectionException) {
                storage.discard(dir);
            }
            throw ex;
        } catch (RuntimeException ex) {
            storage.discard(dir);
            throw ex;
        }
    }

    private void validate(MultipartFile file, String extension, int limit) {
        if (file.isEmpty()) throw new BusinessException(BAD_REQUEST, "FILE_MISSING", "文件不能为空");
        if (file.getSize() > limit * 1024L * 1024) {
            throw new BusinessException(PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", extension + " 文件不能超过 " + limit + " MiB");
        }
        String name = file.getOriginalFilename();
        if (name != null && name.length() > 255) {
            throw new BusinessException(BAD_REQUEST, "INVALID_FILENAME", "文件名不能超过 255 个字符");
        }
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(extension)) {
            throw new BusinessException(UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE_TYPE", "请上传 MP4 视频和 PDF 论文");
        }
    }

    public ReportDetailVO getReport(long id, long userId) {
        // 他人、无主和不存在的报告统一按未找到处理。
        Report report = mapper.selectOne(new QueryWrapper<Report>().eq("id", id).eq("user_id", userId));
        if (report == null) {
            throw new BusinessException(NOT_FOUND, "REPORT_NOT_FOUND", "未找到指定报告");
        }
        String prompt = ReportPrompt.build(report.transcript, report.paperText, report.question);
        return ReportDetailVO.from(report, null, prompt, calls.snapshot());
    }

    public List<ReportListVO> listReports(long userId) {
        // 历史列表不加载论文、转写和回答等长文本
        var query = new QueryWrapper<Report>()
                .select("id", "video_name", "paper_name", "question", "analysis_mode", "created_at")
                .eq("user_id", userId)
                .orderByDesc("created_at", "id");
        return mapper.selectList(query).stream().map(ReportListVO::from).toList();
    }
}
