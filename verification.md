2026-12-20T13:51:19 Codex V0.1-Step1 javac --release 21 + java 运行 21.0.13.1+2-LTS，Maven 21.0.13.1，原 Java 17.0.11。ffmpeg 9.1 合成音频，ffprobe 9.1 读取 pcm_s16le duration=1.000000。独立 cmd 未调整优先级。
2026-12-20T14:04:48 Codex V0.1 Step 2 · PyMuPDF 两份单页全文断言通过，唯一差异 84→82。Poppler 渲染和六页抽帧检查通过。ffprobe H264 / AAC 各 70.000000 秒，FFmpeg mean_volume -23.6 dB，max_volume -0.5 dB。未运行 ASR 或问答。
2026-12-20T14:40:58 Codex V0.1 Step 6.1 本机 Java 21、MySQL 8.0.43 3306。mvn package 3 tests, 0 failures, 0 errors, 0 skipped, BUILD SUCCESS。npm run build 通过。GET 8080 和 5173 /api/reports 均 200 []，两个库最终 0 行。Edge node .local/smoke.cjs PASS form, reset, failed request, refresh recovery, mobile。首次同事务 JDBC 插入与 MyBatis 查询返回缓存空列表，拆分测试后通过。刷新定位改用按钮角色。详见 .local/jar.log、ui.log、api.log。
2026-12-20T14:58:19 Codex V0.1-6.2 | mvn -B -ntp package: Tests run: 6, Failures: 0, Errors: 0, Skipped: 0. npm run build 通过。ffprobe pcm_s16le,16000,1,70.000000。Edge 上传两版均 388 字符，仅 84→82；无音轨错误恢复、移动布局、重置通过。HTTP 无音轨和 301 秒视频 422，11 MiB PDF 和 51 MiB 视频 413，扩展名 415，空问题 400，失败前后目录 1→1，GET []。

2026-12-20T15:11:15 Codex V0.1 Step 6.3 · mvn package 9 项通过，npm run build 成功。Edge 三个问题、两版 PDF 提示词仅 84→82，未知音频 422（1/0），恢复成功。两个并发 5 秒延迟请求各耗时 5853 ms，独立 1/1。未调用外部服务。

2026-12-20T15:12:58 Codex V0.1 Step 6.4 · 后端打包 9 项通过，前端构建通过。Edge 两版 POST 均 201，MySQL 两行 MOCK，转写 277 字符，论文 388 字符。浏览器重载和后端重启后 GET 详情除 audioSeconds 和 calls 外与原始响应逐字段一致，调用次数 0/0。测试库回滚为 0 行。

## 2026-12-20 · Codex · V0.2 Step 6

在 backend 目录运行 .\mvnw.cmd test "-Dtest=BenchmarkIT" "-Dbench.smoke=true" 验证 18 次 HTTP 请求，再运行 .\mvnw.cmd package "-Dtest=*Test,BenchmarkIT"。14 项通过，0 失败、错误及跳过，打包成功。完整运行 20261220_161752_a6808e78 共 26 个独立请求 ID、26 条服务端计时，16 次 201、10 次预期 502。MySQL 实验库 16 行，开发库维持 3 行，测试库 0 行。两组各预热一次、串行五次。HTTP 中位数 436.48 / 1201.51 ms，LLM 中位数 209.00 / 1007.20 ms。两次并发请求报告独立。每种模型的首调失败后可恢复，持续失败及空内容未落库。仅模拟，无真实推理、付费或前端变更。未执行 Step 8 的故意错误断言实验。复跑见 docs/v0.2-benchmark.md，原始数据仅保留在本机 .local/benchmarks/v0.2/ 下。

## 2026-12-20 · Codex · V0.2 Step 8 通过

在 0954456 上从 backend 运行 `.\mvnw.cmd test "-Dtest=BenchmarkIT"`。首轮 20261220_162018_16892754 与临时副本编译重叠，仅留存。单独复跑 20261220_162045_951e79b5 用于验收。每组先预热一次，再串行五次，固定原样本与问题，无重试。证据目录为本地 .local/benchmarks/v0.2/20261220_162045_951e79b5/。

| 旧版 Step 2 | 当前 | 差异 | 证据 |
| --- | --- | --- | --- |
| 0 和 1000 ms 各单测一次，HTTP 491.50 和 1480.58 ms | 200 和 1000 ms 两组 HTTP 中位数 422.58 和 1252.82 ms | 当前组间 +830.24 ms，超出预期 30.24 ms。两版条件不同，不能推算版本提速 | .codex/v02-step2-154415/results.md 和 summary.md |
| 无阶段数据 | LLM 中位数 206.94 和 1010.81 ms | 组间 +803.87 ms，偏差 +3.87 ms | requests.jsonl、server.log |
| 请求级计数 | 各正式组 ASR、LLM 均各调用 5 次 | 调用次数不随等待改变。写库调用波动 8.33 至 91.96 ms，可影响 HTTP，不足以单独解释偏差 | summary.csv |

共 26 条请求与日志关联，含预热及并发各 2 条。16 次 201，10 次预期 502 均无报告 ID、无写入计时、行增量为 0。两种模型首调失败后下次恢复，持续失败与空内容均失败。实验库 16 行 MOCK，开发库保持 3 行。未测试真实模型、外部服务或稳定 P99。

在 .codex/step8-20261220-162022 的 backend 临时副本，把 MockScenarioTest 的总调用预期从 4 改成 3，运行 `.\mvnw.cmd test "-Dtest=MockScenarioTest#firstFailureResetsWithInstance"`，实得 4，退出 1。恢复后同命令退出 0，源码摘要一致。证据 red.log、green.log。未修改实现。

## 2026-12-20 · Codex · V0.2a Step 6 开发回归

- 旧版 8035041，独立库与本机两个 Edge 上下文。甲乙用 report.mp4、paper-v1.pdf 提交不同问题，刷新均可见 #1 和 #2。快照还原到独立空库后核对两条记录与路径，6 个原件及音频文件摘要一致。执行增量 SQL 保留两个 NULL 所属人，开发库仍 3 行，原测试库 0 行。
- 代码 83767cf、d009f06。临时 Redis 绑定 127.0.0.1:16381（本机缺少 Redis，用 Maven Central 的 com.github.codemonstur:embedded-redis:1.4.3 提供的 Windows Redis 5.0.14.1，只作本机临时验证，未加入应用依赖）。在 backend 设 SPRING_DATA_REDIS_PORT 后执行 `.\mvnw.cmd package "-Dtest=*Test,BenchmarkIT"`，23 项通过，0 失败、错误或跳过。frontend 执行 `npm.cmd run build` 通过。
- 本地 .local/benchmarks/v0.2a/20261220_170443_93d99760 下 26 条报告请求，16 次成功和 10 次预期失败，16 条 MOCK 报告。各组独立注册登录，未接真实模型。登录过期、连续错误及重试窗口、匿名 401 与已登录错误 400、跨账号 404、同名文件和未认领报告覆盖在回归中。
- 独立实例的并发重名注册得到 201/409。已有会话在新启动的第二个应用实例读取为 200，在另一实例退出 204 后旧令牌读取为 401。使用未监听的独立 Redis 端口模拟故障，登录、列表、上传、退出均 503。启动空 Redis 后旧会话 401，重新登录和读取均为 200。没有在原开发环境停机，也未演练生产故障转移。
- 新版两个独立浏览器注册、同名上传、刷新重新登录后各见本人一条报告。旧 ID 和对方 ID 均为 404。退出后列表消失，旧凭证 401，另一账号 200，同浏览器重新登录乙只见乙的报告。新标签不继承令牌，375 像素视口未见水平溢出。未单独注入浏览器迟到响应。
- 排错记录：MockMvc 表单 header 链式调用导致编译时类型丢失，改为先保留表单对象。基线账号生成曾包含 UUID 连字符导致 400，改为取去除连字符后的子串。首次跨标签自动化误用便捷页面，改为显式浏览器上下文后通过。Step 7、8、9 尚未开展。

## 2026-12-20 · Codex · V0.2a Step 8

[双账号正式对照与失败样本](docs/learn/v0.2a/step8.md) · 甲乙各见 2 条变为各见 1 条。主动退出后重放 401。短 TTL 下页面提示可能先于服务端实际到期，保留为 Step 6 待修项。

## 2026-12-20 · Codex · V0.2b Step 8

最初跳过 Step 6 时，仅旧版复测和临时表实验通过。以下正式复验替代该阶段结论。

## 2026-12-20 · Codex · V0.2b 正式复验

[完整证据与失败样本](docs/learn/v0.2b/step7-8.md) · [运行说明](docs/learn/v0.2b/run.md)。提交 56a5342、f2fa8f9、ea30dad，隔离库实测通过。

- 后端 mvn -o -B package 29 项通过。mvn -o -B test -Dtest=BenchmarkIT 单独通过，26 次含预热的本地模拟请求，16 次成功、10 次预期失败。前端 npm run build 通过。
- 空库、V0.2a 旧库各启动两次。甲乙共 59 条报告，关联 55 份视频、2 份论文，逐条核对原件摘要。异常结构和缺文件测试库均在建立迁移历史前拒绝。
- 真实 Edge 预览验证新增后原 50 条按 24、24、2 读取、刷新显示新增、同名搜索、跨账号隔离及复用分析。并发上传四份同内容只生成一个资料 ID。
- 万行合成资料表对照索引可见性。小账号带游标查询底层迭代器输出 49 → 25，包含查询仍读 1202 行。没有验证真实模型、跨实例存储或生产负载。

2026-12-20T23:10:23 Codex v0.3-5 文档链接、基线字节数、错误码、问题和样本 SHA-256 核对通过。仅设计，未执行服务测试，双实例与故障断言待 Step 6。

## V0.3 Step 6 · 2026-12-20T23:17:57 · Codex

在 backend 设置 SPRING_DATA_REDIS_PORT=16381，mvn -o -B package 36/36 通过。首轮未指定 Redis 端口，登录 503，修正后通过。MinIO 下载 410，改用本地 s3rver@3.7.1。node smoke.cjs 18161 new → 停 A → node smoke.cjs 18162 reuse → 隔离库注入触发器 → node smoke.cjs 18162 bad → 停对象服务 → node smoke.cjs 18162 down。首轮 B 尚未启动完成、闲置连接中断各出现一次，待就绪后复测。最终独立运行上传与复用 201，摘要 2/2 一致，入库失败 500 回滚，断连 503，详情 200。详见 [记录](docs/learn/v0.3/step6.md)。未实测原生 MinIO 权限及崩溃恢复。完整输出在 .local/v036/{package,build2,build3,build4,smokeA,smokeB,final,failure,down,rows}.log。

2026-12-20T23:41:28 Codex V0.3-8 · .local/v038-2338 下 node run.cjs old local shared，node observe.cjs，node verify.cjs，node summary.cjs old local shared。old/local/shared PASS（含预期失败），同名双文件摘要及旧路径复核通过。停 A 后复用 500/500/201，回滚新增文件 3/0/0。实际为同机 S3 替身，原生 MinIO 未测。原始日志和命令见 docs/learn/v0.3/step8.md。

2026-12-20T23:49:07 Codex V0.3-10 直接归档，15 道题编号连续，83 处本地链接路径均存在，git diff --check 通过，node verify.cjs 三组离线复核通过。仅文档，无业务改动。

## 2026-12-21 · V0.3a 媒体与并发迁移

使用两个版本各两个 JVM、MySQL、Redis、原生 MinIO、FFmpeg 和 Chromium。两个实例均定位至第 40 秒。MP3 与音轨均为 70 秒，接收 16 KiB 后取消，500 ms 后临时文件数均为 0。停掉本轮 MinIO 后删除，旧地址返回 404，恢复后原件与封面仍在，清理表有两条 FAILED。见[实验数据与边界](docs/learn/v0.3a/step8.md)。

迁移保护复测使用三个独立空库和一个 V3 库，六次空库启动均成功，V3 并发升级只执行一次 V4。运行 `node backend/src/test/media.mjs 18581 18582` 两项通过。归档时在 backend 运行 `./mvnw -o package -Dtest=DatabaseMigrationTest`，4 项通过，前端 `npm run build` 通过。未执行完整后端测试集。会话材料见[复习卡](docs/learn/v0.3a.md)与[题目及答案](docs/learn/v0.3a/interview.md)。

## 2026-12-21 · V0.4 分片上传

V5 迁移测试 4 项通过，前端构建通过。双实例媒体回归 2 项通过。真实接口脚本验证 11 片乱序、缺片、并发重复、内容冲突、非法长度及越界、跨用户访问和摘要错误。补齐第 2 号分片后仅新增一条媒体，下载 SHA-256 与输入一致。见[运行命令](docs/learn/v0.4/step6.md)。

本机同一 26,347,126 字节视频三轮直传与分片耗时中位数分别为 335 和 1101 ms，后端临时空间峰值为 52,715,520 和 26,365,952 字节。另用 25 MiB 视频在确认四片时刷新，重选后重新发送五片。未跑完整后端测试集，2 GiB 仅验证初始化。见[实验记录](docs/learn/v0.4/step8.md)和[题目及答案](docs/learn/v0.4/interview.md)。

## 2026-12-21 · V0.5 断点续传

后端打包通过（跳过 Maven 测试），前端构建通过。双实例续传、11 片乱序及两项媒体回归脚本通过。五片样本确认四片后刷新，重选文件仅发送编号 4，累计视频字节从 47,185,920 降至 26,214,400。下载 SHA-256 与输入相同。丢弃完成响应后自动重试返回原视频 ID，两个后端并发合并只生成一条媒体记录。

实测覆盖 Redis 进度重建、隔离 Redis 停机与恢复、应用重启、MinIO 缺片重传、放弃上传和账号切换。通过提前调整任务到期时间验证拒绝续传与清理。未自然等待 24 小时，未实测完整 2 GiB 传输或合并中强制终止。见[运行命令](docs/learn/v0.5/step6.md)、[实验对照和故障证据](docs/learn/v0.5/step8.md)。

## 2026-12-21 · V0.5a 授权链接同步导入

后端打包（跳过 Maven 测试）、前端构建、导入接口、Chromium 页面和双实例续传回归通过。本机视频源延迟 5 秒，独立账号首次导入从点击到取得资料卡共 5,682 ms。原件回读摘要一致，重复提交复用同一视频，静音视频可入库。中断、超时、无效媒体、超限、来源限制和工具缺失均按预期拒绝，验收结束时两个实例的临时工作目录为空。

见[运行命令](docs/learn/v0.5a/step6.md)及[实验对照](docs/learn/v0.5a/step8.md)。未验证公网下载、客户端中途断开、强制终止 JVM 或大规模并发。

2026-12-21T20:55:25 Codex V1.0 Step 6～8 · mvn -o test 41/41，前端 build 和 Chrome 模拟接口 1/1 通过，真实联调 #70 到 #31 通过。三轮 63 次，30 成功，33 拒绝，重启遗留 5 个任务。MinIO 不可用，使用 local。命令和证据见 docs/learn/v1.0/step6.md、step8.md，完整日志 .local/v10async/full.log、run.log、.local/sv10browser/actual.log。

2026-12-21T21:05:20 Codex V1.0 Step 8 MinIO 补测完成。MinIO 19408 私有桶 sv10minio 与 4 个原件哈希通过，匿名访问 403。同步 63 成功，异步 30 成功 33 拒绝。MinIO 专项 4/4，真实浏览器 #76 报告 #98 通过。额外突发 4/6 导致原脚本断言失败，已保留 minio-burst.tsv，改为分阶段确认工人启动后通过 5/6，重启遗留 5 条。详见 docs/learn/v1.0/step8.md 与 .local/minio10/ 的 sync.log、async.log、gate.log、browser.log。

2026-12-21T21:17:18 Codex V1.0 Step 10 · 复习卡 docs/learn/v1.0.md、设计笔记 step5.md、题库 interview.md 和交接已归档。Step 9 按要求改书面题解，未逐题口试。Node 本地复核 243 个链接目标、16 个唯一题号及回答、126 条并发记录与 5 条重启遗留，git diff --check 通过。本步仅改文档，未重跑应用测试。

2026-12-21 Codex V1.1 Step 1 · 295426e · backend 下 mvn -o -Dtest=AnalysisTaskApiTest#acceptsBeforeModelReturnsAndRestrictsOwnership -Dsv.test.backend=minio -Dspring.config.additional-location=file:../.local/minio10/gate.properties -Dmaven.surefire.debug test。1/1 通过。仅单任务集成验证，未跑额外单测、浏览器或真实模型。完整输出 .codex/v11-maven.log 和 .codex/v11-socket.log。

2026-12-21 Codex V1.1 Step 2–3 · SerialBaselineTest 1/1 通过，5 条时间线顺序校验通过。复现命令见 docs/learn/v1.1/step2-3.md，原始数据 baseline.txt，完整 Maven 输出 .local/v11/baseline.log。仅隔离集成测试和只读审查，未测试真实模型、子线程异常或全量回归。

## 2026-12-21 · Codex · V1.1 Step 6～8

后端本地全量 47/47、MinIO 专项 12/12（部分重跑）、BenchmarkIT 冒烟 1/1 通过。固定延迟两版各 15 条，单条中位数 6081 → 4086 ms，四并发整批 12103 → 8105 ms。已逐条检查汇合顺序和重叠。损坏 PDF、ASR 超时、解析队满均无生成、无成功报告。真实 FFmpeg 与 PDFBox 小样本 1/1，模型为模拟。持续吞吐、生产资源限制与真实模型未测。命令与原始数据见 docs/learn/v1.1/step6.md、step8.md、faults.txt。完整输出在 .local/v11run/{full,minio,smoke}.log、.local/v11bench/{serial,parallel}.log、.local/v11real/real.log。

## 2026-12-21 · Codex · V1.1 Step 10

按要求跳过逐题口试。[题库](docs/learn/v1.1/interview.md) 共 8 个主题，编号 1～30 连续，每题均有参考答案。[复习卡](docs/learn/v1.1.md) 和交接入口已核对。两版各 15 条记录重新计算，单任务、四并发整批、重叠时间中位数分别为 6081/12103/0 与 4086/8105/2007 ms。Step 10 未修改业务代码，沿用 Step 8 测试结果。

## 2026-12-22 · V1.2 Step 10

[题库](docs/learn/v1.2/interview.md) 共 6 个主题、30 题，均有参考答案，跳过闭卷。核对本地链接和[实验记录](docs/learn/v1.2/step8.md)。沿用 Step 6 后端 49/49 结果。Step 8 的 20 条任务各有一份报告、一次模拟 ASR 和一次模拟 LLM 调用，首次观测积压归零为 304.94 秒。任务 21 无路由时返回 503，恢复后未补发。Step 10 仅归档，未重跑业务测试。
