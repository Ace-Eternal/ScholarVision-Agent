package com.scholarvision.vo;

public record MaterialPreview(String question, String videoName, String paperName,
                              String videoPath, String paperPath, String audioPath,
                              double audioSeconds, String paperText) {}
