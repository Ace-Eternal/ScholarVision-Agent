CREATE TABLE analysis_tasks (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    video_id BIGINT NOT NULL,
    paper_id BIGINT NOT NULL,
    question VARCHAR(500) NOT NULL,
    status VARCHAR(16) NOT NULL,
    report_id BIGINT,
    error_message VARCHAR(512),
    started_at DATETIME(6),
    finished_at DATETIME(6),
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
