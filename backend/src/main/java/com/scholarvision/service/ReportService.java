package com.scholarvision.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.scholarvision.entity.Report;
import com.scholarvision.mapper.ReportMapper;
import com.scholarvision.vo.ReportListVO;
import com.scholarvision.vo.MaterialPreview;
import com.scholarvision.exception.BusinessException;
import com.scholarvision.storage.FileStorageService;
import com.scholarvision.media.AudioExtractor;
import com.scholarvision.media.PdfTextExtractor;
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

    public ReportService(ReportMapper mapper, FileStorageService storage, AudioExtractor audio, PdfTextExtractor pdf) {
        this.mapper = mapper;
        this.storage = storage;
        this.audio = audio;
        this.pdf = pdf;
    }

    public MaterialPreview prepare(MultipartFile video, MultipartFile paper, String question) {
        question = question.strip();
        if (question.isEmpty() || question.length() > 500) {
            throw new BusinessException(BAD_REQUEST, "INVALID_QUESTION", "请填写 1 到 500 个字符的问题");
        }
        validate(video, ".mp4", 50);
        validate(paper, ".pdf", 10);
        var dir = storage.save(video, paper);
        try {
            var mp4 = dir.resolve("video.mp4");
            var wav = dir.resolve("audio.wav");
            var document = dir.resolve("paper.pdf");
            double seconds = audio.extract(mp4, wav);
            String text = pdf.extract(document);
            return new MaterialPreview(question, video.getOriginalFilename(), paper.getOriginalFilename(),
                    storage.relative(mp4), storage.relative(document), storage.relative(wav), seconds, text);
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
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(extension)) {
            throw new BusinessException(UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE_TYPE", "请上传 MP4 视频和 PDF 论文");
        }
    }

    public List<ReportListVO> listReports() {
        // 历史列表不加载论文、转写和回答等长文本
        var query = new QueryWrapper<Report>()
                .select("id", "video_name", "paper_name", "question", "analysis_mode", "created_at")
                .orderByDesc("created_at", "id");
        return mapper.selectList(query).stream().map(ReportListVO::from).toList();
    }
}
