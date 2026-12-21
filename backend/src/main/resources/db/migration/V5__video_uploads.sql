CREATE TABLE video_uploads (
    upload_id CHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    file_size BIGINT NOT NULL,
    file_sha256 BINARY(32) NOT NULL,
    chunk_size INT NOT NULL,
    total_chunks INT NOT NULL,
    status VARCHAR(16) NOT NULL,
    video_id BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at DATETIME NOT NULL,
    INDEX (status, expires_at),
    FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE video_upload_parts (
    upload_id CHAR(36) NOT NULL,
    part_index INT NOT NULL,
    size_bytes INT NOT NULL,
    sha256 BINARY(32) NOT NULL,
    object_key VARCHAR(512) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (upload_id, part_index),
    FOREIGN KEY (upload_id) REFERENCES video_uploads(upload_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
