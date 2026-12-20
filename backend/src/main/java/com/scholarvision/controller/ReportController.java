package com.scholarvision.controller;

import com.scholarvision.service.ReportService;
import com.scholarvision.vo.ReportListVO;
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
}
