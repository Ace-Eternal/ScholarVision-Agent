# V0.4 Step 6 · 分片上传运行与验证

## 本机启动

使用 JDK 21、Node.js 24、MySQL 8、Redis、私有 MinIO、FFmpeg 和 ffprobe。按 [V0.3 存储说明](../v0.3/step6.md) 准备独立私有桶并设置端点与凭据。用独立的空库或 V4 库副本，避免让旧版后端连接升级后的数据库。

[Flyway V5](../../../backend/src/main/resources/db/migration/V5__video_uploads.sql) 自动创建任务表 `video_uploads` 和分片表 `video_upload_parts`。分片表以任务 ID 和数字编号作为联合主键，外键引用任务表。原件继续使用 `videos` 表。数据库、Redis 和私有桶由两个实例共享，本地目录各自独立。

| 环境变量 | 隔离运行示例 |
| --- | --- |
| SV_DATABASE、SCHOLARVISION_AUTH_PREFIX | 均为 sv04step6，提前创建数据库 |
| SCHOLARVISION_BACKEND、SCHOLARVISION_MINIO_BUCKET | minio、step6 |
| SCHOLARVISION_MINIO_ENDPOINT | http://127.0.0.1:19408 |
| SERVER_PORT、SV_STORAGE | 实例 A 用 18601、../.local/v04/a，实例 B 用 18603、../.local/v04/b |
| SV_API_PORT | 前端设置为 18601 |

通过本机环境提供 `SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`、`SCHOLARVISION_MINIO_ACCESS_KEY` 和 `SCHOLARVISION_MINIO_SECRET_KEY`。如设置了 `SPRING_DATASOURCE_URL`，确认它指向隔离库，该设置优先于 `SV_DATABASE`。

1. 在 backend 执行 `./mvnw package -Dtest=DatabaseMigrationTest`。迁移测试会创建独立测试库，需要建库权限。依赖缓存完整时可加 `-o`。
2. 在 backend 执行 `java -jar target/scholarvision-backend-0.1.0.jar`。双实例验证时另开终端设置实例 B 的端口和目录，执行同一条命令。
3. 在 frontend 执行 `npm ci` 安装包含 hash-wasm 的依赖，执行 `npm run build`，然后执行 `npm run dev -- --port 18602`。打开本机 18602 端口，注册、登录，在资料库选择视频。等待保存成功后刷新资料。

## 接口与使用边界

资料列表的 `chunkedVideos` 表示后端是否支持分片。配置 MinIO 后，页面对大于 5 MiB 的 MP4 启用分片，最大 2 GiB，视频仍限 5 分钟。其余视频走直传。本地存储模式仅支持视频直传，最大 50 MiB。PDF 保持 10 MiB 直传。

[上传控制器](../../../backend/src/main/java/com/scholarvision/controller/VideoUploadController.java) 的三个请求均需登录，路径前缀为 `/api/videos/uploads`。服务端从登录身份取得用户 ID。

| 请求 | 输入 | 成功响应 |
| --- | --- | --- |
| POST 前缀本身 | JSON 包含 fileName、fileSize、fileSha256 | 201，返回 uploadId、chunkSize、totalChunks、maxConcurrency、expiresAt |
| PUT /{id}/parts/{index} | 从 0 编号，application/octet-stream，Content-Length 和 X-Chunk-SHA256 | 200，返回 index、size、sha256 |
| POST /{id}/complete | 无请求体 | 201，返回媒体卡片 |

越界或长度错误返回 400，越权访问任务返回 404，缺片或内容冲突返回 409，任务过期返回 410，文件超限返回 413，摘要不符返回 422，并发超限返回 429。缺片响应包含 `missingParts`。上传不调用模型。

## 验证命令

从仓库根目录运行。换机后如无样本，可在已创建的 .local/v04 目录中使用 `ffmpeg -v error -f lavfi -i testsrc2=size=1280x720:rate=25 -t 60 -c:v libx264 -preset ultrafast -b:v 7350k eleven.mp4` 生成视频，确认超过 50 MiB。测试脚本会注册独立账号。

- `node backend/src/test/uploads.mjs 18601 .local/v04/eleven.mp4` 验证至少 11 片乱序、缺片、重复、冲突、越界、摘要、权限和原件回读。
- `node backend/src/test/media.mjs 18601 18603` 验证原有直传、跨实例播放、删除和重新上传。

本轮迁移测试 4 项、双实例媒体回归 2 项、分片脚本与前端构建通过。Chromium 验证了小文件直传、6 片并发上传、进度显示和重复视频去重。详见[实验记录](step8.md)。
