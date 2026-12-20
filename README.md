# ScholarVision · V0.2 Step 6

2026-12-20 · Codex

[本地基线实验与复跑说明](docs/v0.2-benchmark.md) · 在 backend 目录执行 `.\mvnw.cmd test "-Dtest=BenchmarkIT"`。每次使用独立的本机 MySQL 实验库和存储目录。

单机开发环境。Vue 3 经 Vite 代理调用 Spring Boot 3.5.9。只注册本地 MOCK 客户端，不调用外部模型。

## 上传与解析

运行后端和测试前，确认终端可执行 `ffmpeg -version` 和 `ffprobe -version`。集成测试使用仓库内的 fixtures/v0.1 样本和临时目录。请从 backend 目录启动，默认存储根目录为 ../storage，可通过 SV_STORAGE 指定绝对路径。

打开 http://127.0.0.1:5173/ ，选择 fixtures/v0.1 中的 report.mp4、paper-v1.pdf，填写问题并点击“开始模拟分析”。展开提示词，再换 paper-v2.pdf 提交。论文证据应分别包含 84 和 82。也可在仓库根目录运行：

```powershell
curl.exe -i -F "video=@fixtures/v0.1/report.mp4" -F "paper=@fixtures/v0.1/paper-v1.pdf" -F "question=提升多少个百分点？" http://127.0.0.1:5173/api/reports
```

| 请求 | 结果 |
|---|---|
| POST /api/reports | 接收 video、paper、question。模拟分析成功后写入 MySQL，返回 201、id、createdAt 和报告详情 |
| GET /api/reports | 200，按创建时间和 ID 倒序列出摘要 |
| GET /api/reports/{id} | 200，按 ID 读取已保存的报告。非法编号返回 400，查无记录返回 404 |

创建成功后历史列表自动刷新。重启后点击“查看详情”即可查看原回答、转写、论文和路径。历史查询不读取原件、不调用模型，audioSeconds 为空，prompt 由当前模板重建。表中只存材料和回答，不保存模板快照。每次成功提交保留 reports/日期/UUID 下的 video.mp4、paper.pdf 和 audio.wav。重复提交会创建新记录。处理失败清理本次文件，数据库提交结果未知时保留原件。

每次各一份 MP4（常见 MP4 品牌，含视频流和音轨，≤50 MiB、≤5 分钟）和文字 PDF（≤10 MiB、≤20 页、与转写合计 ≤20000 字符），问题去除首尾空白后 1～500 字符。ffprobe 检测限时 10 秒，FFmpeg 提取首条音轨限时 30 秒，输出 16 kHz 单声道 PCM 16 位 WAV。PDFBox 3.0.6 逐页提取，按页检查 15 秒预算，单页处理中不能强制中止。前端请求超时为 300 秒。

## 本地模拟

ASR 根据音轨 PCM 摘要匹配样本卡的预置稿（resources/mock/report.txt）。不匹配返回 422 MOCK_AUDIO_UNKNOWN。重新编码或不同 FFmpeg 构建可能改变 PCM。LLM 返回输入长度回执，不判断真实答案。每个请求独立统计调用尝试次数 calls.asr 和 calls.llm，成功分析为 1/1，空问题为 0/0，ASR 失败或 PDF 损坏为 1/0，LLM 失败为 1/1。

测试时可在启动后端的 PowerShell 中设置一个环境变量，例如 `$env:SV_MOCK_DELAY_MS='5000'`。SV_MOCK_FAIL_ASR 或 SV_MOCK_FAIL_LLM 设为 true 可模拟对应失败。恢复默认值（延迟 0、失败开关 false）后重启后端。

## 首次初始化

需要 JDK 21、Node 22.12+ 和运行在 127.0.0.1:3306 的 MySQL 8。当前电脑已初始化。新环境从仓库根目录执行 `mysql -h 127.0.0.1 -u root -p`，登录后执行以下命令。

```sql
CREATE DATABASE IF NOT EXISTS scholarvision CHARACTER SET utf8mb4;
CREATE DATABASE IF NOT EXISTS scholarvision_test CHARACTER SET utf8mb4;
USE scholarvision;
SOURCE database/schema.sql
USE scholarvision_test;
SOURCE database/schema.sql
```

在仓库根目录的 `.local/application.properties` 中填写 `spring.datasource.password` 属性，用户名默认 root，可用 `spring.datasource.username` 覆盖。也可使用环境变量 SPRING_DATASOURCE_USERNAME 和 SPRING_DATASOURCE_PASSWORD。该本地文件不提交。测试库专供集成测试，运行前 reports 应为空，测试写入会回滚。

## 启动

从仓库根目录打开两个 PowerShell 窗口。后端工作目录必须是 backend，以便加载本地配置。已安装 Maven 时也可以使用 mvn。

```powershell
Set-Location backend
.\mvnw.cmd spring-boot:run
```

前端首次安装或锁文件变化时执行 npm ci。

```powershell
Set-Location frontend
npm ci
npm run dev
```

访问 http://127.0.0.1:5173/ ，点击历史报告旁的“刷新”。空库显示“暂无历史报告”。接口错误会出现独立提示。通过 Ctrl+C 停止自己启动的服务。

## 本地验证

在 backend 执行 `.\mvnw.cmd package`，在 frontend 执行 `npm run build`。两个服务都运行时验证直连与代理。

```powershell
curl.exe -i http://127.0.0.1:8080/api/reports
curl.exe -i http://127.0.0.1:5173/api/reports
```

预期均为 HTTP 200 和 JSON 数组。列表按创建时间、ID 倒序，仅返回摘要。依次阅读 frontend/src/components/ReportHistory.vue、frontend/src/api/report.ts、backend/src/main/java/com/scholarvision 下的 controller、service、mapper 和 database/schema.sql。

需求来源见 ScholarVision-Roadmap.md 第 172 行和 fixtures/v0.1/README.md。
