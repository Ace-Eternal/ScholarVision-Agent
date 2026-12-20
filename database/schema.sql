-- 2026-12-20 Codex，先在客户端选择开发库或测试库
CREATE TABLE IF NOT EXISTS reports (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    video_name VARCHAR(255) NOT NULL,
    video_path VARCHAR(512) NOT NULL,
    paper_name VARCHAR(255) NOT NULL,
    paper_path VARCHAR(512) NOT NULL,
    audio_path VARCHAR(512) NOT NULL,
    question VARCHAR(500) NOT NULL,
    transcript LONGTEXT NOT NULL,
    paper_text LONGTEXT NOT NULL,
    answer LONGTEXT NOT NULL,
    analysis_mode VARCHAR(16) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_reports_created (created_at DESC, id DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
