-- 2026-12-20 Codex，新库初始化。旧库使用 upgrade-v0.2a.sql。
CREATE TABLE IF NOT EXISTS users (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(32) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_users_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS reports (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NULL,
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
    INDEX idx_reports_created (created_at DESC, id DESC),
    INDEX idx_reports_owner_created (user_id, created_at DESC, id DESC),
    CONSTRAINT fk_reports_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
