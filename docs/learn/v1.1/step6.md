# V1.1 Step 6 · 两路解析

2026-12-21 · Codex · 基线 295426e。资料库任务和同步报告共用 ReportService.generate，接口与数据库结构保持不变。无 OCR、MQ 或付费调用。

## 运行方式

JDK 21、Maven、FFmpeg、ffprobe、MySQL、Redis 19579。按 [V1.0 环境说明](../v1.0/minio.md) 准备 MinIO 和本机配置。在 backend 下执行，测试账户、会话前缀和数据库由测试基类隔离。

```powershell
$config = '-Dspring.config.additional-location=file:../.local/application.properties,file:../.local/minio10/gate.properties'
$storage = '-Dscholarvision.storage=../.local/v11run/work'
mvn -o $config $storage test
mvn -o $config $storage '-Dtest=AnalysisTaskApiTest,MaterialParserTest,MockFailureTest' '-Dsv.test.backend=minio' test
mvn -o $config $storage '-Dtest=BenchmarkIT' '-Dbench.smoke=true' test
```

## 实现边界

- [MaterialParser](../../../backend/src/main/java/com/scholarvision/service/MaterialParser.java) 使用独立 4 线程、4 等待位、AbortPolicy。原总控仍为 2 线程、3 等待位。额外一条 asr-deadline 线程只负责发出中断请求。两个 supplyAsync 各自返回结果，thenCombine 只负责合并。总控用带时限的 get 等待，可响应中断。
- [ModelCalls](../../../backend/src/main/java/com/scholarvision/client/ModelCalls.java) 在调用线程取得实际计数器，通过函数绑定给 ASR，退出时恢复线程上下文。ASR 和 LLM 按顺序写入。两路分别记录耗时，由总控汇总到 [ReportTimings](../../../backend/src/main/java/com/scholarvision/service/ReportTimings.java)。
- scholarvision.analysis.asr-timeout-ms 默认 120000，parse-timeout-ms（同前缀）默认 180000，均为正数。前者从转写开始算，后者覆盖两路等待，含排队，不含存储、LLM 和落库。沿用取音 30 秒、PDF 逐页检查 15 秒。测试中单独缩短时限，生产值未校准。
- 一路失败时允许另一路收尾，保留业务错误。整体超时、总控中断或部分提交失败时，用 FutureTask.cancel(true) 请求中断。实际运行与收尾使用同一监视器，取消过的排队任务即使随后出队也不会读文件。[媒体进程](../../../backend/src/main/java/com/scholarvision/media/AudioExtractor.java) 在退出前确认子进程终止。若底层调用忽略中断，总控可能超过时限继续等，期间延迟释放工作目录。队满时未受理的总控请求返回 503，已受理但解析被拒的任务记 FAILED。

[源码断点](step7.md) · [复测](step8.md)
