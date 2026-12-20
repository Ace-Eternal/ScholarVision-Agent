CREATE TABLE videos (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    file_path VARCHAR(512) NOT NULL,
    size_bytes BIGINT NOT NULL,
    sha256 BINARY(32) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_videos_digest (user_id, sha256),
    UNIQUE KEY uk_videos_owner (user_id, id),
    CONSTRAINT fk_videos_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE papers (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    file_path VARCHAR(512) NOT NULL,
    size_bytes BIGINT NOT NULL,
    sha256 BINARY(32) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_papers_digest (user_id, sha256),
    UNIQUE KEY uk_papers_owner (user_id, id),
    CONSTRAINT fk_papers_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE reports
    ADD COLUMN video_id BIGINT NULL,
    ADD COLUMN paper_id BIGINT NULL,
    ADD INDEX idx_reports_video (user_id, video_id),
    ADD INDEX idx_reports_paper (user_id, paper_id),
    ADD CONSTRAINT fk_reports_video FOREIGN KEY (user_id, video_id) REFERENCES videos(user_id, id),
    ADD CONSTRAINT fk_reports_paper FOREIGN KEY (user_id, paper_id) REFERENCES papers(user_id, id);
