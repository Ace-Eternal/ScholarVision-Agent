package com.scholarvision.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.IdType;
import java.time.LocalDateTime;

@TableName("reports")
public class Report {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long userId;
    public Long videoId;
    public Long paperId;
    public String videoName;
    public String videoPath;
    public String paperName;
    public String paperPath;
    public String audioPath;
    public String question;
    public String transcript;
    public String paperText;
    public String answer;
    public String analysisMode;
    public LocalDateTime createdAt;
}
