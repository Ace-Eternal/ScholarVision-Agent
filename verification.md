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
