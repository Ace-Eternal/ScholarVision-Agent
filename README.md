# ScholarVision · V1.2

资料库分析通过 RocketMQ 5.3.2 分发。启动后端前请按[运行说明](docs/learn/v1.2/step6.md)启动 NameServer 和 Broker，创建主题并确认路由。模拟实验中，暂停消费后提交的 20 条任务全部完成。Broker 离线时登记的任务 21 未自动补发。

[复习卡](docs/learn/v1.2.md) · [30 道题与参考答案](docs/learn/v1.2/interview.md) · [故障对照](docs/learn/v1.2/step8.md) · [换机交接](HANDOFF.md)

### V1.1 音频与论文并行解析

2026-12-21 · Codex · 音频转写与论文取文并行，两路成功后生成一次报告。固定延迟对照中，单任务中位数从 6.081 秒降至 4.086 秒。真实模型和持续吞吐尚未验证。

[复习卡](docs/learn/v1.1.md) · [30 道面试题与参考答案](docs/learn/v1.1/interview.md) · [运行与验收](docs/learn/v1.1/step6.md) · [实验数据](docs/learn/v1.1/step8.md) · [换机交接](HANDOFF.md)

### V1.0 有界线程池

[单页复习卡](docs/learn/v1.0.md) · [16 道面试题与参考答案](docs/learn/v1.0/interview.md) · [线程池设计取舍](docs/learn/v1.0/step5.md) · [换机交接](HANDOFF.md)

本机 MinIO 已配置。参见 [Windows 启动与复测](docs/learn/v1.0/minio.md) 和 [同机同步与异步对照](docs/learn/v1.0/step8.md)。应用仍默认使用本地磁盘，复测时通过专用配置启用 MinIO。

2026-12-21 · Codex · 资料库分析现由独立线程池执行，Flyway V6 新增 analysis_tasks。网页显示任务编号，轮询至终态。进程异常退出后尚无自动恢复。[运行与验收](docs/learn/v1.0/step6.md) · [源码与断点](docs/learn/v1.0/step7.md) · [并发与重启实验](docs/learn/v1.0/step8.md)

### V0.5a 链接导入资料

[链接导入复习卡](docs/learn/v0.5a.md) · [4 道面试题](docs/learn/v0.5a/interview.md) · [运行说明](docs/learn/v0.5a/step6.md) · [源码与断点](docs/learn/v0.5a/step7.md) · [实验报告](docs/learn/v0.5a/step8.md)

### V0.5 断点续传资料

[断点续传复习卡](docs/learn/v0.5.md) · [30 道面试题与参考答案](docs/learn/v0.5/interview.md) · [运行说明](docs/learn/v0.5/step6.md) · [源码与断点](docs/learn/v0.5/step7.md) · [实验报告](docs/learn/v0.5/step8.md)

### V0.4 分片上传资料

[分片上传复习卡](docs/learn/v0.4.md) · [30 道面试题与参考答案](docs/learn/v0.4/interview.md) · [运行说明](docs/learn/v0.4/step6.md) · [源码与断点](docs/learn/v0.4/step7.md) · [实验报告](docs/learn/v0.4/step8.md)

### V0.3a 媒体管理资料

[单页复习卡](docs/learn/v0.3a.md) · [20 道面试题与参考答案](docs/learn/v0.3a/interview.md) · [源码与知识点](docs/learn/v0.3a/step7.md) · [运行说明](docs/learn/v0.3a/step6.md) · [双实例验收](docs/learn/v0.3a/step8.md)

[V0.3 原件存储配置与回退](docs/learn/v0.3/step6.md) · [三组对照实验](docs/learn/v0.3/step8.md)。默认写本地，可配置 MinIO。

[V0.2b 复习卡](docs/learn/v0.2b.md) · [V0.2b 验收](docs/learn/v0.2b/step7-8.md) · [交接进度](HANDOFF.md)

2026-12-21 · Codex

[资料库、升级与回滚](docs/learn/v0.2b/run.md) · [本地基线实验](docs/v0.2-benchmark.md) · [学习目录](docs/learn/README.md)

单机开发环境。Vue 3 经 Vite 代理调用 Spring Boot 3.5.9。只注册本地 MOCK 客户端，不调用外部模型。

## 上传与解析

资料库支持同步导入授权 MP4 直链。需安装 yt-dlp 和 curl，配置 `SCHOLARVISION_IMPORT_ORIGIN` 后启用，填写单个受信任来源的协议、主机和可选端口。仅允许 HTTPS 或显式配置的本机 HTTP 127.0.0.1，禁止重定向。文件上限 50 MiB、视频最长 5 分钟、下载进程默认等待 60 秒。参见[本地样本源与运行命令](docs/learn/v0.5a/step6.md)。

配置私有 MinIO 后，资料库对超过 5 MiB 的 MP4 启用分片上传，最大 2 GiB，时长上限 5 分钟。浏览器最多并发上传 3 片，后端按编号合并并校验 SHA-256。本地存储模式仅支持视频直传，上限 50 MiB。V0.5 沿用 Flyway V5 的两张上传表。

上传中刷新页面后，重新登录原账号并选择相同文件。在任务创建后 24 小时内，浏览器会补传服务端确认缺失的分片。点击“放弃上传”会终止该任务，后台定期回收临时对象。完成响应丢失时，浏览器可用同一任务重试合并请求。详见[双实例运行与验证](docs/learn/v0.5/step6.md)。

资料库上传 MP4 后点击“刷新资料”。视频卡片支持封面、拖动播放、导出 MP3、取消下载、再次分析和删除。静音视频可保存和播放。导出音频需要 FFmpeg 支持 libmp3lame。

运行后端和测试前，确认终端可执行 `ffmpeg -version` 和 `ffprobe -version`。集成测试使用仓库内的 fixtures/v0.1 样本和临时目录。请从 backend 目录启动，默认存储根目录为 ../storage，可通过 SV_STORAGE 指定绝对路径。

打开 http://127.0.0.1:5173/ 注册登录。默认显示资料库。分别上传 fixtures/v0.1/report.mp4 和 paper-v1.pdf，点“刷新资料”，在两个页签各选一份，填写问题并点击“使用已选资料分析”。可继续提问。切换到“上传分析与历史”可直接提交一对文件，或查看以前的报告。换 paper-v2.pdf 复测，论文证据应分别包含 84 和 82。

| 请求 | 结果 |
|---|---|
| POST /api/user/register | JSON 提交 username、password，成功 201，重名 409 |
| POST /api/user/login | 200，返回随机 Bearer 令牌与有效期。错误凭据 401，达到失败窗口限制后 429 |
| POST /api/user/logout | 204，仅撤销当前令牌 |
| GET /api/videos、/api/papers | 按用户和 ID 倒序取页，limit 默认 24，范围 1–100，before 为展示末项 ID，q 为文件名包含搜索。返回 items、hasMore、nextBefore、chunkedVideos |
| POST /api/videos/import | 登录后提交 JSON 字段 url，成功返回 201 和资料卡。未配置来源时返回 503 |
| POST /api/videos/uploads | 初始化或恢复同一账号、大小和文件摘要对应的有效任务 |
| GET /api/videos/uploads/{id} | 查询任务状态，上传中返回核实后的 uploadedParts |
| DELETE /api/videos/uploads/{id} | 放弃上传中的任务，成功返回 204 |
| PUT /api/videos/uploads/{id}/parts/{index} | 提交二进制分片和 X-Chunk-SHA256，编号从 0 开始 |
| POST /api/videos/uploads/{id}/complete | 首次完成与成功重试均返回 201 和视频资料卡，缺片返回 409 和 missingParts，原视频已删除返回 410 |
| POST /api/videos、/api/papers | 单个 multipart 字段 file，201 返回资料卡。账号内同类型同内容复用资料 ID 与首次名称 |
| GET /api/videos/{id}/cover | 获取 JPEG 封面，缺少封面时页面显示占位图 |
| POST /api/videos/{id}/tickets | purpose 为 stream 或 audio，返回绑定路径与登录会话的 10 分钟凭证地址 |
| GET /api/videos/{id}/stream | 完整响应 200，单段 Range 成功返回 206，越界或多段返回 416 |
| GET /api/videos/{id}/audio | 导出第一条音轨为 MP3，无音轨时返回 422 |
| DELETE /api/videos/{id} | 逻辑删除后清理无引用对象。cleaned=false 表示仍有清理失败项 |
| POST /api/analysis-tasks | JSON 提交自己的 videoId、paperId（十进制字符串）和 question。202 返回 taskId，队满返回 503 ANALYSIS_BUSY |
| GET /api/analysis-tasks/{taskId} | 仅本人可查。返回 status、reportId、errorMessage，成功后按 reportId 获取报告 |
| POST /api/reports/from-materials | 同步基线接口，参数同异步提交，201 返回新报告 |
| POST /api/reports | 接收 video、paper、question。模拟分析成功后写入 MySQL，返回 201、id、createdAt 和报告详情 |
| GET /api/reports | 200，按创建时间和 ID 倒序列出摘要 |
| GET /api/reports/{id} | 200，按 ID 读取已保存的报告。非法编号返回 400，查无记录返回 404 |

注册、登录允许匿名请求。播放和导出可用媒体凭证，其余接口要求 Bearer 凭证。历史只展示本人资料，详情不暴露文件路径。读取历史不调用模型，audioSeconds 为空，prompt 由当前模板重建。新原件和封面按账号、类型及 UUID 存放。分析 WAV 和导出 MP3 使用请求独立的临时目录。重复分析会创建新报告。数据库提交结果未知时保留原件。

直接提交到 POST /api/reports 时，每次各一份 MP4（常见 MP4 品牌，含视频流和音轨，≤50 MiB、≤5 分钟）和文字 PDF（≤10 MiB、≤20 页、与转写合计 ≤20000 字符），问题去除首尾空白后 1～500 字符。ffprobe 检测限时 10 秒，FFmpeg 提取首条音轨限时 30 秒，输出 16 kHz 单声道 PCM 16 位 WAV。PDFBox 3.0.6 逐页提取，按页检查 15 秒预算，单页处理中不能强制中止。前端分析请求超时为 300 秒。

## 本地模拟

ASR 根据音轨 PCM 摘要匹配样本卡的预置稿（resources/mock/report.txt）。不匹配返回 422 MOCK_AUDIO_UNKNOWN。重新编码或不同 FFmpeg 构建可能改变 PCM。LLM 返回输入长度回执，不判断真实答案。每个请求独立统计调用尝试次数 calls.asr 和 calls.llm，成功分析为 1/1，空问题为 0/0，ASR 失败或 PDF 损坏为 1/0，LLM 失败为 1/1。

测试时可在启动后端的 PowerShell 中设置一个环境变量，例如 `$env:SV_MOCK_DELAY_MS='5000'`。SV_MOCK_FAIL_ASR 或 SV_MOCK_FAIL_LLM 设为 true 可模拟对应失败。恢复默认值（延迟 0、失败开关 false）后重启后端。

## 首次初始化

需要 JDK 21、Node 22.12+、MySQL 8（127.0.0.1:3306）与 Redis（默认 127.0.0.1:6379）。先读[迁移说明](docs/learn/v0.2b/run.md)。新项目只需建空库，应用启动将执行 Flyway。旧版 database/schema.sql 留作 V0.2a 升级夹具。以下示例用独立库名，避免接管已有开发库。

```sql
CREATE DATABASE scholarvision_v04 CHARACTER SET utf8mb4;
```

在仓库根目录的 `.local/application.properties` 中填写 `spring.datasource.password` 属性，用户名默认 root，可用 `spring.datasource.username` 覆盖。也可使用环境变量 SPRING_DATASOURCE_USERNAME 和 SPRING_DATASOURCE_PASSWORD。该本地文件不提交。集成测试需要本机 MySQL 建库权限与独立 Redis，自动创建 sv_test_ 前缀的随机库，业务写入回滚，库结构保留。

## 启动

从仓库根目录打开两个 PowerShell 窗口。后端工作目录必须是 backend，以便加载本地配置。已安装 Maven 时也可以使用 mvn。

```powershell
Set-Location backend
$env:SV_DATABASE='scholarvision_v04'
$env:SV_STORAGE='../.local/v04-files'
$env:SCHOLARVISION_AUTH_PREFIX='sv_v04'
.\mvnw.cmd spring-boot:run
```

前端首次安装或锁文件变化时执行 npm ci。

```powershell
Set-Location frontend
npm ci
npm run dev
```

访问 http://127.0.0.1:5173/ ，登录后进入“上传分析与历史”，点击历史报告旁的“刷新”。空库显示“暂无历史报告”。接口错误会出现独立提示。通过 Ctrl+C 停止自己启动的服务。令牌仅保存在当前页面内存，刷新页面后需重新登录。

## 本地验证

在 backend 执行 `.\mvnw.cmd package`，在 frontend 执行 `npm run build`。两个服务都运行时验证直连与代理。

```powershell
curl.exe -i http://127.0.0.1:8080/api/reports
curl.exe -i http://127.0.0.1:5173/api/reports
```

上述匿名请求预期均为 401 SESSION_INVALID，登录后的列表按创建时间、ID 倒序，仅返回本人摘要。

需求及样本见 [V0.5a 路线图](ScholarVision-Roadmap.md#sv-0-5a) 和 [样本说明](fixtures/v0.1/README.md)。
