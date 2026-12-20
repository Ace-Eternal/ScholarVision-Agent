package com.scholarvision.controller;

import com.scholarvision.service.ReportService;
import com.scholarvision.vo.ReportListVO;
import com.scholarvision.vo.ReportDetailVO;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseStatus;
import com.scholarvision.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import java.util.List;
import java.security.Principal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReportController {
    private final ReportService service;

    public ReportController(ReportService service) {
        this.service = service;
    }

    @GetMapping("/api/reports")
    public List<ReportListVO> listReports(Principal principal) {
        return service.listReports(Long.parseLong(principal.getName()));
    }

    @PostMapping(value = "/api/reports", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public ReportDetailVO upload(MultipartHttpServletRequest request, Principal principal) {
        var videos = request.getFiles("video");
        var papers = request.getFiles("paper");
        if (videos.size() != 1 || papers.size() != 1 || request.getMultiFileMap().size() != 2) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "FILE_MISSING", "请各上传一个视频和一份论文");
        }
        String[] questions = request.getParameterValues("question");
        return service.createReport(videos.getFirst(), papers.getFirst(),
                questions != null && questions.length == 1 ? questions[0] : "", Long.parseLong(principal.getName()));
    }

    @GetMapping("/api/reports/{id}")
    public ReportDetailVO detail(@PathVariable String id, Principal principal) {
        try {
            long value = Long.parseLong(id);
            if (value > 0) return service.getReport(value, Long.parseLong(principal.getName()));
        } catch (NumberFormatException ignored) {
            // 非数字与超范围编号统一返回参数错误
        }
        throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_ID", "报告编号必须为正整数");
    }
}
