package com.scholarvision.vo;

import com.scholarvision.entity.Report;
import java.time.LocalDateTime;

public record ReportListVO(Long id, String videoName, String paperName, String question,
                           String analysisMode, LocalDateTime createdAt) {
    public static ReportListVO from(Report report) {
        return new ReportListVO(report.id, report.videoName, report.paperName,
                report.question, report.analysisMode, report.createdAt);
    }
}
