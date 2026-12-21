# V0.5 Step 6 · 启动与续传验证

## 隔离环境

使用 JDK 21、Node.js 24、MySQL 8、独立 Redis、私有 MinIO、FFmpeg 和 ffprobe。分片上传不调用模型。沿用 [Flyway V5](../../../backend/src/main/resources/db/migration/V5__video_uploads.sql)，本版没有新增迁移。按[首次初始化](../../../README.md#首次初始化)准备独立空库，按[存储说明](../v0.3/step6.md)创建私有桶。

本机两台后端实例共享以下配置。换机时改用自己的隔离资源，在运行后端的终端设置环境变量。

| 变量 | 实验值 |
| --- | --- |
| `SV_DATABASE`、`SCHOLARVISION_AUTH_PREFIX` | 均为 `sv05isolated` |
| `SPRING_DATA_REDIS_PORT` | `19579`，本机独立 Redis |
| `SCHOLARVISION_BACKEND` | `minio` |
| `SCHOLARVISION_MINIO_ENDPOINT` | `http://127.0.0.1:19408` |
| `SCHOLARVISION_MINIO_BUCKET` | `sv05isolated` |

通过本机环境提供 `SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`、`SCHOLARVISION_MINIO_ACCESS_KEY` 和 `SCHOLARVISION_MINIO_SECRET_KEY`。若已设置 `SPRING_DATASOURCE_URL`，它会覆盖默认连接地址，应核实数据库名。

1. 在 `backend` 执行 `./mvnw package -DskipTests` 构建。首次构建需要下载 Redisson 等依赖。此命令跳过 Maven 测试，接口验证单独运行。
2. 两个终端分别进入 `backend`，执行下列两条命令，每个终端运行一条。单实例浏览器操作只需要第一条。

```sh
SERVER_PORT=19501 SV_STORAGE=../.local/v05/data19501 java -jar target/scholarvision-backend-0.1.0.jar
SERVER_PORT=19503 SV_STORAGE=../.local/v05/data19503 java -jar target/scholarvision-backend-0.1.0.jar
```

3. 在 `frontend` 执行 `npm ci`、`npm run build` 和 `SV_API_PORT=19501 npm run dev -- --port 18602 --strictPort`。打开本机 18602 端口，注册登录，在资料库选择大于 5 MiB 的 MP4。固定使用同一浏览器来源和代理端口，便于观察本地任务记录。

## 复测入口

在仓库根目录执行。第一个脚本要求文件恰好 26,214,400 字节，第二个要求至少 11 片。使用有权处理的有效 MP4，时长不超过 5 分钟。本机样本保存在 Git 忽略目录，换机需另行携带。脚本创建实验账号，分别验证[双实例续传](../../../backend/src/test/resume.mjs)、[乱序与边界](../../../backend/src/test/uploads.mjs)及[小文件媒体](../../../backend/src/test/media.mjs)。

```sh
node backend/src/test/resume.mjs 19501 19503 .local/v04/s8/26214400.mp4
node backend/src/test/uploads.mjs 19501 .local/v04/eleven.mp4
node backend/src/test/media.mjs 19501 19503
```

浏览器开发者工具开启保留请求日志，筛选 `/api/videos/uploads`。重新登录并重选同一文件后，观察 GET 返回的 `uploadedParts` 及后续 PUT 编号。清空本地记录时，POST 仍可按账号、文件摘要与大小恢复有效任务。点击“放弃上传”会发出 DELETE，成功返回 204。首次完成和重复完成均返回 201，核对视频 ID。详见[实验与故障记录](step8.md)。
