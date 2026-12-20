# ScholarVision 换机交接与学习进度

2026-12-20 · Codex · 仓库 [Ace-Eternal/ScholarVision-Agent](https://github.com/Ace-Eternal/ScholarVision-Agent) · 分支 `main`

**当前停在 V0.1 Step 9 第四轮加试。** 核心代码已完成，Step 7 已复盘，用户明确跳过独立 Step 8。先恢复环境或继续面试，不要直接进入 V0.2。

## 给下一台电脑上的 Codex

> 请先读根目录 HANDOFF.md、README.md 和 docs/learn/v0.1.md。用中文辅导我学习 Java 后端。换机后先核对 Git 进度与环境，已有材料不要覆盖。沿用本地 MOCK，不调用付费模型，不上传材料，不 push。按小功能拆分本地提交，提交范围写 V0.1。继续面试时一次只问一题，等我作答再点评、纠错、给参考答案并更新复习卡。下一题是“进程和线程有什么区别？为什么 Spring Boot 可以同时处理多个用户的 HTTP 请求？”

## 先把最新代码带过去

旧机工作目录为 `D:\ScholarVision-Agent`。交接前本地最后一笔提交是 `b363103`（面试复习卡），本地记录的 `origin/main` 是 `ce43563`（Step 6.2）。两者相差 9 笔提交，另有本交接文档提交。未推送，未联网刷新远程引用。**仅从 GitHub 克隆可能缺少 Step 6.3 以后的工作。**

推荐将随附的 `ScholarVision-V0.1.bundle` 和本文一起复制到新电脑。在文件所在目录打开 PowerShell，使用一个不存在的新目录：

```powershell
git clone -b main ./ScholarVision-V0.1.bundle ScholarVision-Agent
Set-Location ScholarVision-Agent
git remote set-url origin https://github.com/Ace-Eternal/ScholarVision-Agent.git
git log -3 --oneline
git status -sb
git branch --contains b363103
```

确认当前分支包含 `b363103`，根目录有 HANDOFF.md。克隆包会先把包里的 main 当作 origin/main；上面只改了远程地址。联网后用 `git fetch origin` 再检查 `git status -sb` 及 `git log --oneline origin/main..HEAD`。如果远端已有新提交，先比较差异，保留双方工作。已有同名仓库时换一个新目录克隆，不要覆盖。包只含生成时 main 的完整提交历史，后续新增提交需要重新打包。

## 换机启动清单

1. 安装 Git、JDK 21、Node.js 22.12+、MySQL 8、FFmpeg 与 ffprobe。旧机参考为 Windows、Java 21.0.13.1、Maven 3.9.11、Node 22.22.0、MySQL 8.0.43、FFmpeg 9.1。保留旧 JDK 也可以，确认 JAVA_HOME 和 Maven 实际使用 21。仓库有 Maven Wrapper，首次下载构建依赖需联网或已有缓存。
2. 从仓库根目录按 [README 首次初始化](README.md#首次初始化) 创建 `scholarvision` 和 `scholarvision_test`，分别运行 [database/schema.sql](database/schema.sql)。测试库的 reports 表须为空。默认连 127.0.0.1:3306。测试库连接在集成测试中单独指定，换端口时也要核对。
3. 在根目录创建 `.local/application.properties`，用新机 MySQL 账号填写 `spring.datasource.username` 和 `spring.datasource.password`，一行一项。也可设置环境变量 SPRING_DATASOURCE_USERNAME、SPRING_DATASOURCE_PASSWORD。不要把凭据写入 Git。无需模型密钥。
4. 在 backend 目录执行 `.\mvnw.cmd package`，通过后执行 `.\mvnw.cmd spring-boot:run`。另一终端在 frontend 目录执行 `npm ci`、`npm run build`、`npm run dev`。macOS/Linux 使用 `./mvnw`。两端启动目录会影响配置及默认文件位置。
5. 打开 [前端](http://127.0.0.1:5173/) 和 [后端列表](http://127.0.0.1:8080/api/reports)。新库返回 [] 属正常现象。使用 [样本目录](fixtures/v0.1/) 的 report.mp4 和 paper-v1.pdf，问“视频与论文是否一致？”，点击“开始模拟分析”。记下新 ID，换 paper-v2.pdf 重提。展开提示词比较 84 和 82，再重启后端并按 ID 查看详情。

### 代码、样本与历史数据的区别

Git 包含源码、固定样本、初始化 SQL、测试及文档。**不含 MySQL 数据、storage/ 中的上传原件和音频、.local/ 本机配置、.codex/ 工作记录及构建依赖。** 学习可直接在新库重跑样本。旧机曾生成 #1 和 #2 两份模拟报告，新机不一定沿用相同编号。

如需原样保留旧历史，在旧机根目录执行 `mysqldump -u root -p --single-transaction --no-tablespaces --result-file=scholarvision.sql scholarvision`，另行带走导出文件和完整的 storage/。只在新机空开发库执行 `mysql -u root -p scholarvision` 后输入 `SOURCE scholarvision.sql`，不要覆盖已有库或导入测试库。将 storage/ 放回仓库根目录或设置 SV_STORAGE 指向复制后的根目录。导出文件另行保管，不要提交。此次未导出数据库。

## 已做到哪里

| 阶段 | 当前状态与证据 |
|---|---|
| Step 1–5 | 旧机环境、固定样本、请求路径、分层与方案已完成。换机需要重建环境 |
| Step 6.1–6.2 | Vue 3 + TypeScript + Vite、Spring Boot 3.5.9 + Undertow、MyBatis-Plus。multipart 三字段 video、paper、question；日期和 UUID 目录隔离。ffprobe 校验、FFmpeg 提取 16 kHz 单声道 WAV，PDFBox 3.0.6 真实取全文 |
| Step 6.3 | ASR 按 PCM 摘要匹配预置稿，LLM 只返回提示词长度回执。无真实模型调用。每请求独立计数，支持模拟失败和延迟 |
| Step 6.4 | POST /api/reports → 201，成功写入 reports；GET /api/reports 查摘要；GET /api/reports/{id} 查原回答，不重跑推理。历史提示词按当前模板重建 |
| Step 7 | [源码路径与三个断点](docs/learn/v0.1-step7.md)。文中 7683b14 为改写提交信息前的旧哈希，现对应 4baeb47 |
| Step 8 | 用户跳过独立验收。开发阶段已有[验证记录](verification.md)，不标记为完成正式验收 |
| Step 9 | [面试复习卡](docs/learn/v0.1.md) 已整理项目介绍、分层、文件上传、媒体处理和 ffprobe 追问。进程与线程尚未回答 |

## 验证依据与常见误判

- 旧机最后一次后端打包 9 项测试通过，前端构建通过。浏览器提交两个样本，分别得到 201 和独立 ID，重启后能查回。创建 ASR/LLM 各 1 次，历史读取各 0 次。以上为旧机结果，新机需要复测。
- 两版 PDF 提取结果均为 388 字符，提示词只有 84→82 的差异。两个回执相同属预期。准确率提升、材料矛盾、人数未知是[真实模型的验收预期](fixtures/v0.1/README.md)，未验证模型理解能力。
- 出现 422 MOCK_AUDIO_UNKNOWN 时先核对原始样本与 FFmpeg 版本。重编码或不同解码结果可能影响 PCM 摘要。不要为通过测试而给所有音频返回同一份稿子。
- 旧机曾遇到同事务中先查空表、再由 JDBC 插入后 MyBatis 仍读到缓存空列表。已将空库与排序场景拆成独立测试。遇到相似问题先核对事务和缓存范围。
- 当前同步串行处理，关闭网页不保证后端停止。重复提交会生成新记录。尚未实现真实 ASR/LLM、PPT、OCR、分片上传、异步队列、RAG 和 Agent。

## 后续顺序

从第四轮加试继续，然后练习模型调用、数据库、Spring、异常处理、系统局限和综合介绍。结束时补全复习卡中的操作复盘、三个易忘文件、真实失败案例和下一版测量项。再按 [ScholarVision-Roadmap.md](ScholarVision-Roadmap.md#sv-0-2) 进入 V0.2 固定基线，分别记录响应时间、报告生成时间、模型调用次数和结果质量，先比较 200 ms 与 1000 ms 的模拟延迟。
