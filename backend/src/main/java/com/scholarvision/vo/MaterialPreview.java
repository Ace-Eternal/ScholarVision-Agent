package com.scholarvision.vo;

import com.scholarvision.client.ModelCalls;

public record MaterialPreview(String question, String videoName, String paperName,
                              String videoPath, String paperPath, String audioPath,
                              double audioSeconds, String paperText, String transcript,
                              String prompt, String answer, String analysisMode, ModelCalls.Counts calls) {}
