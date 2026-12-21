# V1.0 Step 8 首次记录 · 本地磁盘

2026-12-21 · Codex · [旧版原始数据](requests.tsv) · [当前 63 次提交](async.tsv) · [异常退出前后记录](restart.tsv)

本页为首次使用 local 的历史记录。后续已补齐 [MinIO 同机复测](step8.md)。

## 如何读这组结果

沿用 report.mp4、paper-v1.pdf 和“基线提高了多少个百分点？”，仅本地 LLM 延迟 5000 ms。三轮各按 1、4、16 并发直连 Undertow，每组等所有受理任务结束再继续。旧版使用 MinIO，本机缺少 MinIO，改用项目内置 local 存储。机器、Node 版本和轮询方式也有差别，不能把毫秒级差值全归因于线程池。

| 指标 | 旧版 | 当前 | 差异 | 证据 |
|---|---|---|---|---|
| 提交至 HTTP 响应 | 201，5111～5503 ms | 202，13～41 ms | 新响应仅含编号 | requests.tsv 的 httpMs 与 async.tsv 的 responseMs（仅 202） |
| 排队 | 未采集 | 6～10516 ms | 两名工人分批处理 | started_at 减 created_at，含事务提交和调度开销 |
| 发起至详情可读 | 5120～5507 ms | 5212～15883 ms | 排队使部分任务更晚完成 | 两表 readMs，当前每 100 ms 查询一次，含首次详情读取 |
| 成功 / 拒绝 | 63 / 0 | 30 / 33 | 限制并发，未证明吞吐提高 | 每次成功都读回同编号报告，33 条 503 均返回 ANALYSIS_BUSY，库中 33 条 REJECTED |
| 进程重启 | 未测 | 5 条未完成 | 内存队列没有自动恢复 | restart.tsv |

## 三轮结果

单位为毫秒，区间为本组受理任务的最小值至最大值，四舍五入。拒绝请求单独计数，响应耗时 29～120 ms。旧版每组全部成功。

| 轮次 | 并发 | 受理 | 排队 | 完成并读回 | 成功 | 拒绝 |
|---|---:|---:|---:|---:|---:|---:|
| 1 | 1 | 27 | 11 | 5366 | 1 | 0 |
| 1 | 4 | 19～37 | 10～5253 | 5383～10613 | 4 | 0 |
| 1 | 16 | 29～41 | 8～10516 | 5460～15883 | 5 | 11 |
| 2 | 1 | 13 | 6 | 5281 | 1 | 0 |
| 2 | 4 | 17～21 | 10～5223 | 5237～10482 | 4 | 0 |
| 2 | 16 | 18～28 | 7～10459 | 5305～15674 | 5 | 11 |
| 3 | 1 | 13 | 7 | 5212 | 1 | 0 |
| 3 | 4 | 13～17 | 7～5319 | 5440～10731 | 4 | 0 |
| 3 | 16 | 14～19 | 8～10387 | 5279～15602 | 5 | 11 |

## 复现与失败样本

1. 按 [Step 6](step6.md) 启动。从根目录运行 `node backend/src/test/async-analysis.mjs`。本次使用归档前的 .local/v10async/measure.mjs，结果在 .local/v10async/1797857521393/rows.json。用下方 SQL 按 taskId 合并排队时长。503 响应未提供编号，相应列留空。
2. 闸门实验见 [rejectsSixthWithoutLeavingPhantomQueue](../../../backend/src/test/java/com/scholarvision/AnalysisTaskApiTest.java#L107)。CountDownLatch 等两个工人均进入 LLM，再提交三个任务，第六次返回 503。放行前断言 2 RUNNING、3 QUEUED、1 REJECTED，放行后仅调用模型五次，五份报告成功。若不符，回 Step 6 检查投递及拒绝路径。
3. 单独运行 `node backend/src/test/async-analysis.mjs stop`，该参数只提交六个任务，不杀进程。查库确认两条运行、三条等待后，仅强制停止自己启动的专用 Java 进程，复用同一库和配置启动同一 JAR。本次 20:53:39 停止 PID 22284，20:53:46 PID 14168 启动完成，20:54:03 复查。#64、66 仍在运行状态，#65、68、69 仍在排队，全部无报告。#67 已拒绝。并发提交的编号顺序不代表投递顺序。该案例留给 V1.2，未尝试自动接管。
4. 重启后用 Chrome 经 Vite 19782 操作真实页面。任务 #70 用 24.585 ms 收到 202，观察三次 RUNNING 后 SUCCEEDED，报告 #31 在 6139 ms 可见，再等 2200 ms 未继续轮询，历史详情返回 200。证据在 .local/sv10browser/actual.log。

```sql
SELECT id, status, report_id, created_at, started_at, finished_at,
       TIMESTAMPDIFF(MICROSECOND, created_at, started_at) / 1000 AS queueMs
FROM analysis_tasks ORDER BY id;
```
