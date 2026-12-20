# ScholarVision 换机交接与学习进度

2026-12-20 · Codex · 仓库 [Ace-Eternal/ScholarVision-Agent](https://github.com/Ace-Eternal/ScholarVision-Agent) · 分支 `main`

**当前到 [V0.2a Step 5 方案设计](docs/learn/v0.2a/step5.md)。** 用户直接进入设计，未进行本版双浏览器实测，账号与 Redis 尚未接入。V0.2 已通过 Step 8，Step 7 跳过，Step 9 面试提前结束。

## 给下一台电脑上的 Codex

> 请先读 HANDOFF.md、[启动说明](README.md) 和 [V0.2a 学习目录](docs/learn/v0.2a/README.md)。用中文辅导 Java 后端。换机先核对 Git 和环境，保留已有材料。使用本地 MOCK，不调用付费模型，不向外部上传材料，不自动 push。无需恢复旧面试。

## 通过 GitHub 交接

**换机前先核对未提交文件。** 在仓库根目录执行 `git status -sb` 和 `git log --oneline origin/main..HEAD`。本次学习目录重组、复习卡和交接更新仍在工作区，单独 push 不会同步未提交内容。需同步时先检查并提交相关文件，再由用户推送。记录 `git rev-parse --short HEAD` 供新机核对。

**新电脑首次克隆**，在目标父目录打开 PowerShell：

```powershell
git clone -b main https://github.com/Ace-Eternal/ScholarVision-Agent.git
Set-Location ScholarVision-Agent
git rev-parse --short HEAD
```

**新电脑已有仓库**，先用 `git status -sb` 检查本地改动。在干净的 main 上执行 `git pull --ff-only origin main`。核对两台电脑的提交号，并确认根目录有 HANDOFF.md 和 [面试复习卡](docs/learn/v0.2/README.md)。如提交号不同，用 `git log -5 --oneline` 检查差异。

## 换机启动清单

1. 安装 Git、JDK 21、Node.js 22.12+、MySQL 8、FFmpeg 与 ffprobe。旧机参考为 Windows、Java 21.0.13.1、Maven 3.9.11、Node 22.22.0、MySQL 8.0.43、FFmpeg 9.1。保留旧 JDK 也可以，确认 JAVA_HOME 和 Maven 实际使用 21。仓库有 Maven Wrapper，首次下载构建依赖需联网或已有缓存。
2. 从仓库根目录按 [README 首次初始化](README.md#首次初始化) 创建 `scholarvision` 和 `scholarvision_test`，分别运行 [database/schema.sql](database/schema.sql)。测试库的 reports 表须为空。默认连 127.0.0.1:3306。测试库连接在集成测试中单独指定，换端口时也要核对。
3. 在根目录创建 `.local/application.properties`，用新机 MySQL 账号填写 `spring.datasource.username` 和 `spring.datasource.password`，一行一项。也可设置环境变量 SPRING_DATASOURCE_USERNAME、SPRING_DATASOURCE_PASSWORD。不要把凭据写入 Git。无需模型密钥。
4. 在 backend 目录执行 `.\mvnw.cmd package`，通过后执行 `.\mvnw.cmd spring-boot:run`。另一终端在 frontend 目录执行 `npm ci`、`npm run build`、`npm run dev`。macOS/Linux 使用 `./mvnw`。两端启动目录会影响配置及默认文件位置。
5. 打开 [前端](http://127.0.0.1:5173/) 和 [后端列表](http://127.0.0.1:8080/api/reports)。新库返回 [] 属正常现象。使用 [样本目录](fixtures/v0.1/) 的 report.mp4 和 paper-v1.pdf，问“视频与论文是否一致？”，点击“开始模拟分析”。记下新 ID，换 paper-v2.pdf 重提。展开提示词比较 84 和 82，再重启后端并按 ID 查看详情。

### 代码、样本与历史数据的区别

Git 包含源码、样本、初始化 SQL、测试和已提交的文档。Step 8 时开发库有 3 条报告，依次用原版、换版、原版论文和同一问题可重建相同输入，新 ID、时间和路径可能不同。实验库、.local 下的原始记录和本机凭据不随 Git 迁移。需要保留原始实验时单独备份对应运行目录。

如需原样保留旧历史，在旧机根目录执行 `mysqldump -u root -p --single-transaction --no-tablespaces --result-file=scholarvision.sql scholarvision`，另行带走导出文件和完整的 storage/。只在新机空开发库执行 `mysql -u root -p scholarvision` 后输入 `SOURCE scholarvision.sql`，不要覆盖已有库或导入测试库。将 storage/ 放回仓库根目录或设置 SV_STORAGE 指向复制后的根目录。导出文件另行保管，不要提交。此次未导出数据库。

## V0.2 · 当前交接基线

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

等待用户发出 [V0.2a Step 6](ScholarVision-Roadmap.md#sv-0-2a) 指令。改动前用隔离副本记录旧版两个独立浏览器的同名文件实验。随后分两批实现账号会话、文件和报告归属，保留旧无主资料隔离，按设计表验证。
