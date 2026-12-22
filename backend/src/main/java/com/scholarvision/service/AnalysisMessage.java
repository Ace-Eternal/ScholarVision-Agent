package com.scholarvision.service;

public record AnalysisMessage(String taskId, String userId, String videoId, String paperId, String target) {
    public static AnalysisMessage of(long task, long user, long video, long paper) {
        return new AnalysisMessage(Long.toString(task), Long.toString(user), Long.toString(video),
                Long.toString(paper), "GENERATE_REPORT");
    }
}
