# V0.3 · Step 1–3 本地双实例基线

2026-12-20 · Codex · 658f1d7 · [路线图](../../../ScholarVision-Roadmap.md#sv-0-3)

## 复现方式与结果

先看本机 .local/v03-baseline-2203/ 的 result.json 和 files.txt，以及 A、B 各自的工作目录。只用本地 MOCK。这个实验在同一台机器运行两个 JVM，不代表生产集群，也没有调用下载接口。

1. 在 backend 构建 V0.2b，复制同一 JAR 至两个独立目录。新建空隔离库 sv_v03_ab_20261220_2203。两端指向同一 SV_DATABASE、同一 Redis 16381 和同一认证前缀。以各自目录为工作目录，设置 scholarvision.storage=files，A 端口 18141，B 端口 18142。A 启动完成再启动 B。复跑使用全新空库、目录和前缀。
2. 在 A 注册、登录，POST /api/reports 提交 [report.mp4、paper-v1.pdf](../../../fixtures/v0.1/README.md) 和问题“对照实验数据”。201，报告 #1，单次端到端 649 ms，ASR/LLM 各 1 次。
3. 同一令牌分别请求两端 GET /api/videos 和 /api/papers。均 200，两端响应逐项相同。B 的 GET /api/reports/1 返回 200，转写、论文正文和回答与 A 一致，模型调用均为 0。
4. B 调用 POST /api/reports/from-materials，传 videoId、paperId 均为字符串 1，问题“再次核对”。返回 500 MATERIAL_MISSING，两种模型调用均为 0，库中仍只有 1 条报告。代码首先查视频，PDF 缺失另以路径检查确认。此时 A 仍运行。

数据库相对目录为 users/1/20261220/929935b8-778d-4630-8e6c-fb964a4a039b/。以工作目录 A/files、B/files 分别拼接同一路径。

| 文件 | A 字节 | A SHA-256 | B |
|---|---:|---|---|
| video.mp4 | 702120 | 08E4462397155956D22ECE7B25F2691E86F62D2A7BFCFD26662A311577ED6C4D | 缺失，无摘要 |
| paper.pdf | 141599 | 4D8ACAF6B6AA238BA1D459C62E542DD6F8FBF18BCD99E8DD53B8FBD80936B1C1 | 缺失，无摘要 |
| audio.wav | 2240078 | 31DDC7FFE63384E15F3EE1484B2F73FCCEE6F2021BC43C0946C7C08C7E978F2D | 缺失，无摘要 |

两份原件与输入摘要相同。视频和论文要长期保留以供复用。WAV 可由视频重建，当前成功后仍保存在磁盘。

## 源码边界

- [FileStorageService.save、relative、original](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java#L28) 把文件写进本机账号目录，保存相对路径，打开时拼本机根目录。discardCopy 和 discard 删除重复副本或失败目录。
- [MaterialService.upload、describe](../../../backend/src/main/java/com/scholarvision/service/MaterialService.java#L130) 读取文件、计算摘要。[saveReport](../../../backend/src/main/java/com/scholarvision/service/MaterialService.java#L176) 登记资料并插入报告。数据库事务不能撤销已完成的文件写入，进程在清理前崩溃仍可能留下文件。
- [ReportService.fromMaterials](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L66) 在第 75–76 行打开两份原件。[generate](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L92) 调用 [FFmpeg](../../../backend/src/main/java/com/scholarvision/media/AudioExtractor.java#L36)、[模拟 ASR](../../../backend/src/main/java/com/scholarvision/client/mock/MockAsrClient.java#L42) 和 [PDFBox](../../../backend/src/main/java/com/scholarvision/media/PdfTextExtractor.java#L16)。[getReport](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L139) 从数据库读取文本，无需重读原件。
- [V3 旧库回填](../../../backend/src/main/java/com/scholarvision/migration/V3__BackfillMaterials.java#L68) 也读取本地原件。受影响字段为 videos.file_path、papers.file_path、reports.video_path、paper_path、audio_path。文件名用于展示，资料 ID 表示数据库关系。

**关键判断**　共享数据库让两端获得相同的相对路径。复制程序不会复制根目录中的文件。
