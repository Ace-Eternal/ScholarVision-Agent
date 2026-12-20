package com.scholarvision.vo;

import com.scholarvision.client.ModelCalls;
import com.scholarvision.entity.Report;
import java.time.LocalDateTime;

public record ReportDetailVO(Long id, LocalDateTime createdAt, String question,
                             String videoName, String paperName, String videoPath, String paperPath,
                             String audioPath, Double audioSeconds, String paperText, String transcript,
                             String prompt, String answer, String analysisMode, ModelCalls.Counts calls) {
    public static ReportDetailVO from(Report report, Double seconds, String prompt, ModelCalls.Counts calls) {
        return new ReportDetailVO(report.id, report.createdAt, report.question, report.videoName, report.paperName,
                report.videoPath, report.paperPath, report.audioPath, seconds, report.paperText, report.transcript,
                prompt, report.answer, report.analysisMode, calls);
    }
}
