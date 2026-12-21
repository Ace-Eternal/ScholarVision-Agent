ALTER TABLE videos
    ADD COLUMN cover_path VARCHAR(512),
    ADD COLUMN duration_ms BIGINT,
    ADD COLUMN has_audio BOOLEAN,
    ADD COLUMN deleted_at DATETIME,
    ADD COLUMN active_digest BINARY(32) GENERATED ALWAYS AS
        (IF(deleted_at IS NULL, sha256, NULL)) STORED,
    ADD UNIQUE KEY uk_active_video (user_id, active_digest),
    DROP INDEX uk_videos_digest;

CREATE TABLE storage_cleanup (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    video_id BIGINT NOT NULL,
    object_path VARCHAR(512) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    error_message VARCHAR(512),
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_cleanup_object (user_id, video_id, object_path),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (user_id, video_id) REFERENCES videos(user_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
