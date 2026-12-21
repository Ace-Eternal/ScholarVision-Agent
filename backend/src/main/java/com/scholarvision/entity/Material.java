package com.scholarvision.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

public abstract class Material {
    @TableId(type = IdType.AUTO)
    public Long id;
    public Long userId;
    public String fileName;
    public String filePath;
    public Long sizeBytes;
    public byte[] sha256;
    public LocalDateTime createdAt;

    @TableName("videos")
    public static class Video extends Material {
        public String coverPath;
        public Long durationMs;
        public Boolean hasAudio;
    }

    @TableName("papers")
    public static class Paper extends Material {}
}
