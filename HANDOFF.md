# ScholarVision 换机交接与学习进度

2026-12-22 · Codex · 仓库 [Ace-Eternal/ScholarVision-Agent](https://github.com/Ace-Eternal/ScholarVision-Agent) · 分支 `main`

## V1.2 · 任务分发与恢复

已完成 Step 1～8 和公共 Step 10。按要求跳过 Step 9 逐题口试，未评分。下次从 [V1.3 Step 1](ScholarVision-Roadmap.md#sv-1-3) 开始，追踪任务登记、Broker 接收和生产者确认。V1.2 尚无独立运行编号。

[复习卡](docs/learn/v1.2.md) · [30 道题与参考答案](docs/learn/v1.2/interview.md) · [设计](docs/learn/v1.2/step5.md) · [运行说明](docs/learn/v1.2/step6.md) · [源码断点](docs/learn/v1.2/step7.md) · [复测证据](docs/learn/v1.2/step8.md)

- main 基线 4024b37。522cba2 后端、5d8ba48 隔离环境、a9e5a61 测试、c2bd378 实验、2db073f 学习笔记，本条随第六笔索引提交归档。未推送，原有 .gitignore 修改未提交。换机前用 `git log --oneline origin/main..HEAD` 核对并携带本地提交。
- JDK 21、Maven、FFmpeg、ffprobe、Docker Compose、RocketMQ 5.3.2，网页另需 Node 24。归档时 MySQL 3306、Redis 19579、MinIO 19408 运行，实验后端 19718、NameServer 19876 和 Broker 19911 已停止。沿用 Flyway V6。Step 8 数据库和私有桶为 sv1283c56bb35，Compose 项目 sv128，Topic analysis-sv128，组 sv128-worker。
- 后端 49/49。模拟模型实验中 20 条排队任务恢复成功，304.94 秒首次观测积压归零。任务 21 在 Broker 离线时返回 503，恢复后仍为 QUEUED。无路由分类需回 Step 6 核对，补发留给 V1.3。未验证真实模型、运行中接管和真实 ACK 丢失。
- 仓库包含 fixtures/v0.1 样本和脱敏实验表。换机重建隔离配置，保留旧实验时另备份数据库、MinIO 桶及 Broker 数据卷。按需携带 .local/v128 的测量程序和脱敏日志。不要提交凭据。

## V1.1 · 音频与论文并行解析

2026-12-21 · Codex · 已完成 Step 1～8 和公共 Step 10。按要求跳过 Step 9 闭卷，已写入全部参考答案，未逐题评分。**下次从 [V1.2 Step 1](ScholarVision-Roadmap.md#sv-1-2) 开始**，先在 V1.1 观察执行中与排队任务的存储位置，预测停机影响。尚未接入 RocketMQ。

[单页复习卡](docs/learn/v1.1.md) · [30 道题与答案](docs/learn/v1.1/interview.md) · [从基线到设计](docs/learn/v1.1/step1-5.md)

[运行与验收](docs/learn/v1.1/step6.md) · [源码断点](docs/learn/v1.1/step7.md) · [复测记录](docs/learn/v1.1/step8.md)

- main 基线 295426e。本地提交 6a8de25（并行实现与测试）、15109bc（实验夹具与数据）、ef2b505（复习卡、题库与笔记）。本条随第四笔索引与交接提交归档，无其他待提交改动。未推送，换机前用 git log --oneline origin/main..HEAD 核对并携带本地提交。
- JDK 21、Maven、FFmpeg、ffprobe、MySQL 8、Redis 5、MinIO，网页另需 Node 24。归档时 MySQL 3306、MinIO 19408/19409 在监听，实验 Redis 19579 已停，19711 和 19782 未监听。沿用 Flyway V6，未新增迁移。默认本地 storage，隔离复测用随机测试库、会话前缀和 sv10minio 私有桶。MinIO 数据在 .local/minio10/data。
- 后端全量 47/47，MinIO 专项 12/12（含重复用例），BenchmarkIT 冒烟 1/1。模拟对照单条中位数降低 32.8%，四并发活跃业务线程峰值 2 → 6。真实小样本仅验证 FFmpeg 与 PDFBox。真实模型、持续吞吐、OCR 未测。忽略中断的任务可延迟清理，重启恢复尚未实现。
- 两份样本已随仓库保存在 fixtures/v0.1。换机按 [环境说明](docs/learn/v1.0/minio.md) 重建服务及本地配置。需要原始数据时另备份配套数据库、桶和本地文件。按需保留脱敏日志 .local/v11run、.local/v11bench、.local/v11real 和 .codex/v11-socket.log。不要提交凭据。

## V1.0 · 有界线程池学习进度

V1.0 Step 1～8 和公共 Step 10 已完成。按要求跳过 Step 9 的逐题闭卷口试，直接归档参考答案。

[单页复习卡](docs/learn/v1.0.md) · [15 题与 SSE 追问](docs/learn/v1.0/interview.md) · [原理、设计与取舍](docs/learn/v1.0/step5.md)

Git 分支 main。V0.5a 基线 3fbfbc1，已提交 46b8ea1（浏览器时间线）、ca7b79a（并发基线）、29611fe（Step 2 交接）。后续按主题提交 dda6428（后端与 V6 迁移）、be7131a（前端轮询）、88b79f3（实验与原始数据）、7bb0d0d（学习笔记和题库），最后一笔更新索引和交接。归档时仅本地提交，尚未推送。

本机依赖 JDK 21、Node 24、FFmpeg、MySQL 8、Redis 5 和 MinIO。归档时 MySQL 3306、MinIO 19408/19409 在监听，实验 Redis 19579、后端 19711 和 Vite 19782 已停。对象保存在 .local/minio10/data，临时工作区为 .local/minio10/work。换机需重建 [MinIO 环境](docs/learn/v1.0/minio.md)、本地配置和凭据。若要保留原任务，另行备份 MySQL 库及对应桶，按需保留 .local/v10、.local/v10async 和 .local/minio10 的原始日志。当前 Windows 账号的加密凭据不能跨机直接使用。

既有验证记录为后端全量 41/41，前端构建、模拟接口和真实浏览器联调通过，补跑 MinIO 专项 4/4。真实模型、生产容量、持续吞吐未测。页面仍用轮询，SSE 仅讨论过。

[浏览器基线](docs/learn/v1.0/step1.md) · [同步并发数据](docs/learn/v1.0/step2.md) · [启动和测试](docs/learn/v1.0/step6.md) · [源码断点与预测题](docs/learn/v1.0/step7.md) · [复测和重启](docs/learn/v1.0/step8.md)

Step 2～5 已讨论。资料库采用 2 个工作线程、3 个等待位和 AbortPolicy。Flyway V6 新增 analysis_tasks。网页每 2 秒查询任务，旧同步接口仍可用于对照。无自动接管、定时补偿或 MQ。Step 7 预测题留在文档，未进行现场问答。

[本机 MinIO](docs/learn/v1.0/minio.md) 已补齐。2026-12-21 同机复测同步 63/63 成功，异步 30 成功、33 明确拒绝，受理 8～67 ms。额外六请求突发曾出现 4 次受理，闸门实验稳定验证 2 执行、3 等待、1 拒绝。重启后 #70、71 仍为 RUNNING，#72～74 仍为 QUEUED，留给 V1.2。新任务 #76 和报告 #98 已通过真实浏览器验证。隔离库、私有桶、Redis 前缀均为 sv10minio。历史 local 数据另见 [首次记录](docs/learn/v1.0/step8-local.md)。

## V0.5a · 授权链接同步导入视频

Step 1～8 和公共 Step 10 已完成。按要求简化 Step 9，归档四题与答案，未逐题口试。

[复习卡](docs/learn/v0.5a.md) · [面试题](docs/learn/v0.5a/interview.md) · [设计取舍](docs/learn/v0.5a/step5.md) · [启动与测试](docs/learn/v0.5a/step6.md) · [源码断点](docs/learn/v0.5a/step7.md) · [实验记录](docs/learn/v0.5a/step8.md)

- 分支 `main`，基线 `625e2c2`。后端 `d51dedc`、前端 `fe76680`、测试 `f1ddfba`、实验与源码 `b5c9750`、复习卡与题库 `289bba5`。本次交接随第六笔提交保存，未推送，无其他待提交改动。
- 环境为 JDK 21、Node.js 24、MySQL 8、Redis、MinIO、FFmpeg、ffprobe、yt-dlp 和 curl。沿用 Flyway V5。MySQL 库、Redis 前缀和 MinIO 桶均为 `sv05aimport`。后端本地目录为 `.local/v05a/data19601/` 和 `.local/v05a/data19603/`。
- 归档时 Vite 19602、后端 19601、缺失工具测试实例 19603、本地样本源 19608 均在监听。MySQL 3306、Redis 19579 和 MinIO 19408 运行中。V0.5 旧服务仍占用 18602 和 19501。换机后需重新配置授权来源，默认关闭链接导入。
- 前后端构建、导入接口、浏览器实验和双实例分片回归通过。本机样本延迟 5 秒时页面等待 5,682 ms。重试可能再次下载，当前没有可恢复的导入任务。公网来源、客户端中途断开、强制终止 JVM、大规模并发及完整 Maven 测试集未验证。
- 换机复测需另行携带授权样本 `.local/v05a/source.mp4`、`.local/v04/s8/26214400.mp4`、`.local/v04/eleven.mp4`。本机 `.local/v05a/` 保存 `step2.md`、`test1.log`、`ui.log`、`timeline.log` 和 `resume.log`。按需携带脱敏记录及 `ui.cjs`，不要复制凭据、签名链接或整份实验目录。

## V0.5 · 断点续传

V0.5 Step 1～8 和公共 Step 10 已完成。Step 9 第 1 题在提示下复习，第 2～13 题已作答。按用户要求直接归档，余下 17 题尚未口试。

[复习卡](docs/learn/v0.5.md) · [30 道题与参考回答](docs/learn/v0.5/interview.md) · [进度丢失理解题](docs/learn/v0.5/step4.md) · [选型](docs/learn/v0.5/step5.md) · [运行说明](docs/learn/v0.5/step6.md) · [源码断点](docs/learn/v0.5/step7.md) · [实验记录](docs/learn/v0.5/step8.md)

### Git 与本机环境

- `main` 基线 `b965efe`。后端 `2ed7091`，前端 `977cdf7`，双实例测试 `9eb74e1`，设计与实验 `f9b703a`，复习卡和题库 `a7b6f23`。交接、路线及索引随最后一笔文档提交保存。本版六笔提交仅在本地，归档范围内没有其他待提交改动。换机前核对 `git status -sb` 和 `git log --oneline origin/main..HEAD`。
- 依赖 JDK 21、Node.js 24、MySQL 8、Redis、私有 MinIO、FFmpeg 和 ffprobe。Redisson 3.52.0 由 Maven 引入。沿用 Flyway V5，无新增迁移。MySQL 保存任务、分片和完成回执，MinIO 保存临时对象、原件及封面。
- 归档时 Vite 18602 代理后端 19501，匿名访问列表返回 401。MySQL 3306、独立 Redis 19579 和 MinIO 19408 运行中。实验库、鉴权前缀及桶名均为 `sv05isolated`。第二个后端 19503、重启实验 19509 和预览 19502 已停止。后端本机目录为 `.local/v05/data19501/`。共享 Redis 6379 不用于本版故障实验。

### 验证与交接材料

- 前端构建、后端打包、双实例续传、11 片乱序及媒体回归通过。25 MiB 视频确认四片后刷新，只补传 5 MiB。截断完成响应后，浏览器重试得到同一个视频 ID。隔离 Redis 恢复和应用重启后进度可查。
- 本机保留 `.local/v05/` 下的 `web.cjs`、`fault.mjs`、`step8.md`、实验日志及 `tasks.tsv`、`objects.json`。换机复测需另行携带授权样本 `.local/v04/s8/26214400.mp4` 和 `.local/v04/eleven.mp4`，按需携带上述脚本及脱敏证据。脚本含本机端口与路径，换机需重新配置。不要复制凭据或整份实验目录。
- 进度查询仍核实 MySQL 与 MinIO。定时清理依赖数据库明细，未覆盖崩溃遗留的无记录对象。合并中途进程退出没有自动恢复机制。未跑完整 Maven 测试集、完整 2 GiB 上传、自然等待 24 小时、合并时强制终止或长时间续约失效。

## V0.4 · 分片上传

V0.4 Step 1～8 及公共 Step 10 已完成。按用户要求跳过 Step 9 逐题口试，已归档全部 30 道题及答案。第 27 题涉及 Step 7 的重试练习。

[复习卡](docs/learn/v0.4.md) · [面试题与答案](docs/learn/v0.4/interview.md) · [方案比较](docs/learn/v0.4/step5.md) · [启动与验证](docs/learn/v0.4/step6.md) · [源码断点](docs/learn/v0.4/step7.md) · [实验与故障复现](docs/learn/v0.4/step8.md)

分支 main，基线 ddfd734。V5 迁移 a1fac66，后端 73ce1d8，前端 a3020a8，接口测试 c0d0468，设计和实验 450cf00，复习卡与题库 cdeb5aa。当前交接文件随最后一笔文档提交保存。均为本地提交，未推送。已有未跟踪目录 `output/` 不属于本版，保留原状。

本版使用应用层分片和后端流式合并，MinIO 存私有临时对象与完整原件。保留先写入对象再复查分片记录的顺序。启动需要 JDK 21、Node.js、MySQL、Redis、FFmpeg、ffprobe，分片功能还需独立 MinIO 私有桶。Flyway V5 新增 video_uploads、video_upload_parts。旧后端无法直接启动于 V5 库。

迁移测试 4 项、双实例媒体回归 2 项、前端构建和 11 片乱序脚本通过。25 MiB 样本确认 4 片后刷新，重选后重新发送 5 片。未验证完整 2 GiB 上传、24 小时过期及强制终止。原始材料位于 `.local/v04/`，包括 baseline.md、eleven.mp4、sample.mp4 及 s8/ 下的实验脚本、日志和 26214400.mp4。换机如需复现实验可另行携带这些样本、脚本和脱敏记录，勿复制凭据。Step 8 隔离库与 Redis 前缀为 sv04step8，桶为 step8。测试用两个后端、Vite 和 sv04measure 已停止，归档时共享 MySQL 和 Redis 仍在运行。

## V0.3a · 媒体管理基线

**V0.3a 已完成媒体功能、并发迁移复测和 [Step 10 文档归档与交接](ScholarVision-Roadmap.md#sv-step-10)。** Step 9 会话练习涵盖播放鉴权、取消下载和并发控制，尚未按最终题单逐题口试。见[单页复习卡](docs/learn/v0.3a.md)、[20 道题与参考答案](docs/learn/v0.3a/interview.md)、[源码笔记](docs/learn/v0.3a/step7.md)和[验收报告](docs/learn/v0.3a/step8.md)。

| 内容 | 本地提交 |
| --- | --- |
| macOS 样本音轨摘要、V4 与并发迁移保护 | 9d30ede、982736e |
| 媒体后端、资料卡、双实例回归 | ac392fa、05f260f、174a769 |
| 设计与实验、复习与面试 | 48f6f1e、a5b2d68 |
| 启动说明、学习索引、验证记录与换机交接 | 007e940 |

本次使用同机两个 JVM、原生 MinIO、MySQL 和 Redis。两个实例同时启动时，各自先获取同一个按库区分的 MySQL 命名锁。V4 升级在隔离库验证，旧后端不能直接使用 V4 库。存储离线时清理失败记录可查，尚未实现自动重试。单机与分布式信号量、租约续期、主动取消 FFmpeg 均属于设计讨论。

本机原始证据位于 `.local/s8-1222/`、`.local/migration-verify/`，含测试数据和凭据，勿提交。Step 8 和迁移复测的专用服务已停止。换机使用新库和新桶，保留故障样本。V0.3a 未重新验证模型分析和历史报告复用。

## 给下一台电脑上的 Codex

> 请先读 HANDOFF.md、[启动说明](README.md) 和 [V1.0 并发基线](docs/learn/v1.0/step2.md)。用中文辅导 Java 后端。换机先核对 Git 和环境，保留已有材料。不调用付费模型，不向外部上传材料，不自动 push。

## 通过 GitHub 交接

**换机前先核对未提交文件。** 在仓库根目录执行 `git status -sb` 和 `git log --oneline origin/main..HEAD`。检查后由用户推送，记录 `git rev-parse --short HEAD` 供新机核对。Git 不同步本机 Redis、MySQL 库及实验目录。

**新电脑首次克隆**，在目标父目录打开 PowerShell：

```powershell
git clone -b main https://github.com/Ace-Eternal/ScholarVision-Agent.git
Set-Location ScholarVision-Agent
git rev-parse --short HEAD
```

**新电脑已有仓库**，先用 `git status -sb` 检查本地改动。在干净的 main 上执行 `git pull --ff-only origin main`。核对两台电脑的提交号，并确认根目录有 HANDOFF.md 和 [面试复习卡](docs/learn/v0.4.md)。如提交号不同，用 `git log -5 --oneline` 检查差异。

## 换机启动清单

1. 安装 Git、JDK 21、Node.js 22.12+、MySQL 8、FFmpeg 与 ffprobe。旧机参考为 Windows、Java 21.0.13.1、Maven 3.9.11、Node 22.22.0、MySQL 8.0.43、FFmpeg 9.1。保留旧 JDK 也可以，确认 JAVA_HOME 和 Maven 实际使用 21。仓库有 Maven Wrapper，首次下载构建依赖需联网或已有缓存。
2. 准备 Redis 和 MySQL 8。按 [README 首次初始化](README.md#首次初始化) 只建独立空库，启动前配置 SV_DATABASE、SV_STORAGE 和 SCHOLARVISION_AUTH_PREFIX。已有数据按[迁移说明](docs/learn/v0.2b/run.md)在备份副本上运行。集成测试需要 Redis 和本地建库权限。
3. 在根目录创建 `.local/application.properties`，用新机 MySQL 账号填写 `spring.datasource.username` 和 `spring.datasource.password`，一行一项。也可设置环境变量 SPRING_DATASOURCE_USERNAME、SPRING_DATASOURCE_PASSWORD。不要把凭据写入 Git。无需模型密钥。
4. 在 backend 目录执行 `.\mvnw.cmd package`，通过后执行 `.\mvnw.cmd spring-boot:run`。另一终端在 frontend 目录执行 `npm ci`、`npm run build`、`npm run dev`。macOS/Linux 使用 `./mvnw`。两端启动目录会影响配置及默认文件位置。
5. 打开 [前端](http://127.0.0.1:5173/) 注册并登录，使用[固定样本](fixtures/v0.1/) 分别提交两版论文。匿名打开后端列表应返回 401。浏览器刷新后需重新登录，另一个账号看不到前一个账号的历史。

### 代码、样本与历史数据的区别

Git 包含源码、样本、初始化 SQL、测试和已提交的文档。实验库、MinIO 对象、.local 下的原始记录和本机凭据不随 Git 迁移。使用 MinIO 时还需保留相同桶名和对象键，确保数据库中的引用能解析到原件和封面。

换机保留历史时，先确认当前 SV_DATABASE 与 SV_STORAGE 的实际值。停止写入，用 mysqldump 导出该库，另行携带匹配的完整存储目录。只恢复到全新空库，再把 SV_STORAGE 指向复制的根目录。已经有 Flyway 历史的库不用设置 SV_BASELINE_V1。备份与账号凭证不提交。

## V0.3 · 原件共享基线

实现 f548c9a、测试 5e961c4、实验 932fc18。见[复习卡](docs/learn/v0.3.md)、[15 道题与参考答案](docs/learn/v0.3/interview.md)、[验证范围](docs/learn/v0.3/step8.md)。当时共享组使用本机 S3 兼容服务，V0.3a 使用原生 MinIO 重新测量了媒体操作。

## V0.2b · 资料库基线

- 预览 [18136](http://127.0.0.1:18136/) → 后端 18135，Redis 16381，隔离库 sv_b2a_old_2144，存储根目录 .local/v02b-accept/files。临时服务重启后需按运行说明启动。原始基线 .local/v02b-s2/ 有 baseline.sql 和 files/，原始复验日志在 .local/v02b-accept/。这些文件和 MySQL 实例不随 Git 迁移。
- 甲乙来自 59 条报告副本。正式实验后甲现有 51 个视频、1 篇论文、53 份报告，乙 5、1、7。复现实验应恢复原始基线到新库，避免再次插入同一原件被去重。sv_b2a_scale_2144 仅有合成元数据，不可用作真实分析。
- 29 项测试、独立 BenchmarkIT、前端构建、双账号 Edge 操作和迁移验收通过。旧报告列表仍全量读取。资料保存在单机目录，未接 MinIO，真实模型质量和生产高并发未验。

## V0.2a · 历史基线

后端、SQL 和回归见 83767cf，前端账号流程见 d009f06。启动时确认前后端版本匹配。开发机的 5173 和 8080 由旧进程占用，本轮使用独立的 18124、18123 和临时 Redis 16381。临时服务不保证重启后仍在。未推送远程。

## V0.2 · 历史基线

- 实现提交依次为 `c89285f`（模拟场景）、`13d4537`（请求计时）、`0954456`（自动化实验）。含实验的打包测试 14 项通过。[验收记录](verification.md) 对应 `8035041`。
- Step 8 独立运行 `20261220_162045_951e79b5`。200 和 1000 ms 两组各预热一次、串行五次。HTTP 中位数 422.58 和 1252.82 ms，LLM 中位数 206.94 和 1010.81 ms。共 26 次请求，16 条成功报告，10 次预期失败均未落库。仅验证模拟链路，未评估真实模型质量或稳定 P99。
- 如需复测，按[实验说明](docs/v0.2-benchmark.md)在 backend 执行 `.\mvnw.cmd test "-Dtest=BenchmarkIT"`。需要本地 MySQL 建库权限，每轮新建独立库和存储目录。前端不参与此实验。
- [学习目录](docs/learn/README.md)按版本归档。[面试题库](docs/learn/v0.2/interview.md)包含三人缓存案例。Redis 结果缓存、幂等和异步任务仍是设计讨论。

## V0.1 · 历史进度

| 阶段 | 当前状态与证据 |
|---|---|
| Step 1–5 | 旧机环境、固定样本、请求路径、分层与方案已完成。换机需要重建环境 |
| Step 6.1–6.2 | Vue 3 + TypeScript + Vite、Spring Boot 3.5.9 + Undertow、MyBatis-Plus。multipart 三字段 video、paper、question；日期和 UUID 目录隔离。ffprobe 校验、FFmpeg 提取 16 kHz 单声道 WAV，PDFBox 3.0.6 真实取全文 |
| Step 6.3 | ASR 按 PCM 摘要匹配预置稿，LLM 只返回提示词长度回执。无真实模型调用。每请求独立计数，支持模拟失败和延迟 |
| Step 6.4 | POST /api/reports → 201，成功写入 reports；GET /api/reports 查摘要；GET /api/reports/{id} 查原回答，不重跑推理。历史提示词按当前模板重建 |
| Step 7 | [源码路径与三个断点](docs/learn/v0.1/step7.md)。文中 7683b14 为改写提交信息前的旧哈希，现对应 4baeb47 |
| Step 8 | 用户跳过独立验收。开发阶段已有[验证记录](verification.md)，不标记为完成正式验收 |
| Step 9 | [面试复习卡](docs/learn/v0.1/README.md) 已整理项目介绍、分层、文件上传、媒体处理和 ffprobe 追问。进程与线程尚未回答 |

## 验证依据与常见误判

- V0.1 阶段后端打包 9 项测试通过，前端构建通过。浏览器提交两个样本，分别得到 201 和独立 ID，重启后能查回。创建 ASR/LLM 各 1 次，历史读取各 0 次。以上为旧机结果，新机需要复测。
- 两版 PDF 提取结果均为 388 字符，提示词只有 84→82 的差异。两个回执相同属预期。准确率提升、材料矛盾、人数未知是[真实模型的验收预期](fixtures/v0.1/README.md)，未验证模型理解能力。
- 出现 422 MOCK_AUDIO_UNKNOWN 时先核对原始样本与 FFmpeg 版本。重编码或不同解码结果可能影响 PCM 摘要。不要为通过测试而给所有音频返回同一份稿子。
- 旧机曾遇到同事务中先查空表、再由 JDBC 插入后 MyBatis 仍读到缓存空列表。已将空库与排序场景拆成独立测试。遇到相似问题先核对事务和缓存范围。
- 当前同步串行处理，关闭网页不保证后端停止。重复提交会生成新记录。尚未实现真实 ASR/LLM、PPT、OCR、分片上传、异步队列、RAG 和 Agent。

## 后续顺序

1. V0.2a 代码基线为 4c53610。短会话下页面可能先清空，服务端仍接受令牌。回修时对齐有效期基准，区分本地清理与服务端确认失效，用慢登录、短 TTL、退出重放复测。详见[失败样本](docs/learn/v0.2a/step8.md)。本轮仅归档，未修复。
2. V1.0 当前进度见文首。复习 V0.5 时可从[题库](docs/learn/v0.5/interview.md)第 14 题继续。
