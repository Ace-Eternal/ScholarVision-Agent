package com.scholarvision.controller;

import com.scholarvision.service.ReportService;
import com.scholarvision.vo.ReportListVO;
import com.scholarvision.vo.MaterialPreview;
import com.scholarvision.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReportController {
    private final ReportService service;

    public ReportController(ReportService service) {
        this.service = service;
    }

    @GetMapping("/api/reports")
    public List<ReportListVO> listReports() {
        return service.listReports();
    }

    @PostMapping(value = "/api/reports", consumes = "multipart/form-data")
    public MaterialPreview upload(MultipartHttpServletRequest request) {
        var videos = request.getFiles("video");
        var papers = request.getFiles("paper");
        if (videos.size() != 1 || papers.size() != 1 || request.getMultiFileMap().size() != 2) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "FILE_MISSING", "请各上传一个视频和一份论文");
        }
        String[] questions = request.getParameterValues("question");
        return service.prepare(videos.getFirst(), papers.getFirst(),
                questions != null && questions.length == 1 ? questions[0] : "");
    }
}
