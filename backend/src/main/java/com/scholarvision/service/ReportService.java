package com.scholarvision.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.scholarvision.client.AsrClient;
import com.scholarvision.client.LlmClient;
import com.scholarvision.client.ModelCalls;
import com.scholarvision.entity.Report;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.mapper.ReportMapper;
import com.scholarvision.media.AudioExtractor;
import com.scholarvision.media.PdfTextExtractor;
import com.scholarvision.service.MaterialService.Kind;
import com.scholarvision.storage.FileStorageService;
import com.scholarvision.storage.FileStorageService.Original;
import com.scholarvision.storage.FileStorageService.Work;
import com.scholarvision.vo.ReportDetailVO;
import com.scholarvision.vo.ReportListVO;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import static org.springframework.http.HttpStatus.*;

@Service
public class ReportService {
    private record Inputs(Original video, Original paper) {}

    private final ReportMapper mapper;

    private final FileStorageService storage;
    private final AudioExtractor audio;
    private final PdfTextExtractor pdf;

    private final AsrClient asr;
    private final LlmClient llm;
    private final ModelCalls calls;
    private final ReportTimings timings;
    private final MaterialService materials;

    public ReportService(ReportMapper mapper, FileStorageService storage, AudioExtractor audio, PdfTextExtractor pdf,
                         AsrClient asr, LlmClient llm, ModelCalls calls, ReportTimings timings, MaterialService materials) {
        this.materials = materials;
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
        return timings.measure("serviceMs", () -> {
            Report report = prepare(question, userId);
            Kind.VIDEO.validate(video);
            Kind.PAPER.validate(paper);
            report.videoName = video.getOriginalFilename();
            report.paperName = paper.getOriginalFilename();
            try (Work work = storage.begin(userId)) {
                Inputs files = timings.measure("storageMs", () ->
                        new Inputs(work.write(video, true), work.write(paper, false)));
                return generate(report, work, files, timings, null);
            }
        });
    }

    public ReportDetailVO fromMaterials(long videoId, long paperId, String question, long userId) {
        return fromMaterials(videoId, paperId, question, userId, timings, null);
    }

    ReportDetailVO fromMaterials(long videoId, long paperId, String question, long userId,
                                 ReportTimings timings, Long taskId) {
        return timings.measure("serviceMs", () -> {
            Report report = prepare(question, userId);
            var video = materials.owned(Kind.VIDEO, userId, videoId);
            var paper = materials.owned(Kind.PAPER, userId, paperId);
            report.videoId = video.id;
            report.paperId = paper.id;
            report.videoName = video.fileName;
            report.paperName = paper.fileName;
            report.videoPath = video.filePath;
            report.paperPath = paper.filePath;
            try (Work work = storage.begin(userId)) {
                Inputs files = timings.measure("storageMs", () -> new Inputs(
                        new Original(video.fileName, video.filePath, video.sizeBytes, video.sha256,
                                work.read(video.filePath, true)),
                        new Original(paper.fileName, paper.filePath, paper.sizeBytes, paper.sha256,
                                work.read(paper.filePath, false))));
                return generate(report, work, files, timings, taskId);
            }
        });
    }

    Report prepare(String question, long userId) {
        if (question == null || question.isBlank() || question.strip().length() > 500) {
            throw new BusinessException(BAD_REQUEST, "INVALID_QUESTION", "请填写 1 到 500 个字符的问题");
        }
        Report report = new Report();
        report.userId = userId;
        report.question = question.strip();
        return report;
    }

    private ReportDetailVO generate(Report report, Work work, Inputs files, ReportTimings timings, Long taskId) {
        Path mp4 = files.video.path();
        Path document = files.paper.path();
        Path wav = work.wav();
        double seconds = timings.measure("audioExtractMs", () -> audio.extract(mp4, wav));
        String transcript = timings.measure("asrMs", () -> asr.transcribe(wav));
        if (transcript == null || transcript.isBlank()) {
            throw new BusinessException(BAD_GATEWAY, "ASR_FAILED", "未获得有效转写");
        }
        String text = timings.measure("pdfExtractMs", () -> pdf.extract(document));
        if (transcript.length() + text.length() > 20000) {
            throw new BusinessException(UNPROCESSABLE_ENTITY, "MATERIAL_TOO_LONG", "转写和论文合计超过 20000 字符");
        }
        String prompt = timings.measure("promptBuildMs", () -> ReportPrompt.build(transcript, text, report.question));
        String answer = timings.measure("llmMs", () -> llm.generate(prompt));
        if (answer == null || answer.isBlank()) {
            throw new BusinessException(BAD_GATEWAY, "LLM_FAILED", "未获得有效回答");
        }
        report.audioPath = "";
        report.transcript = transcript;
        report.paperText = text;
        report.answer = answer;
        report.analysisMode = "MOCK";
        report.createdAt = LocalDateTime.now().withNano(0);
        timings.measure("dbInsertMs", () -> {
            materials.saveReport(report, work, files.video, files.paper, taskId);
            return report.id;
        });
        return ReportDetailVO.from(report, seconds, prompt, ModelCalls.current(calls).snapshot());
    }

    public ReportDetailVO getReport(long id, long userId) {
        // 他人、无主和不存在的报告统一按未找到处理。
        Report report = mapper.selectOne(new QueryWrapper<Report>().eq("id", id).eq("user_id", userId));
        if (report == null) {
            throw new BusinessException(NOT_FOUND, "REPORT_NOT_FOUND", "未找到指定报告");
        }
        String prompt = ReportPrompt.build(report.transcript, report.paperText, report.question);
        return ReportDetailVO.from(report, null, prompt, ModelCalls.current(calls).snapshot());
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
