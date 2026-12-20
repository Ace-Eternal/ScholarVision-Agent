-- 2026-12-20 Codex，仅在已备份且停止写入的 V0.2 库执行一次。保留旧报告为无主记录。
CREATE TABLE IF NOT EXISTS users (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(32) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_users_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE reports
    ADD COLUMN user_id BIGINT NULL AFTER id,
    ADD INDEX idx_reports_owner_created (user_id, created_at DESC, id DESC),
    ADD CONSTRAINT fk_reports_user FOREIGN KEY (user_id) REFERENCES users(id);
