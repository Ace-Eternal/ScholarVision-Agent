# V1.1 Step 2～3 · 串行基线与源码

2026-12-21 · Codex · V1.0 295426e。每组从同时放行开始计时，单位 ms。相同资料、不同问题和任务 ID。取音直接返回，ASR、PDF、生成分别模拟 3、2、1 秒。真实运行 MockMvc、任务池、MinIO、Redis 和 MySQL。每组仅跑一次。

|组 / 任务 → 报告|线程|202|语音 → PDF → 生成|完成|比理论多|
|---|---|---:|---|---:|---:|
|单 / 1 → 1|analysis-1|25|74–3081 → 3082–5083 → 5087–6096|6112|112|
|四 / 2 → 3|analysis-2|18|54–3055 → 3055–5056 → 5056–6057|6067|67|
|四 / 3 → 2|analysis-1|19|41–3048 → 3048–5049 → 5049–6050|6057|57|
|四 / 4 → 5|analysis-2|19|6109–9110 → 9111–11111 → 11112–12113|12129|129|
|四 / 5 → 4|analysis-1|19|6096–9102 → 9103–11103 → 11103–12104|12110|110|

单任务三项各调用 1 次，四并发各 4 次。两工作线程分两批执行，理论完成点为 6000、12000 ms。差额含受理、读文件、调度、落库等。阶段用 nanoTime，完成取数据库 finished_at 减放行前数据库时间，含取时往返误差。任务内部未见重叠。

## 复现

按 [本机配置](../v1.0/minio.md) 启动隔离服务。在项目根目录准备新的 .local/v11，复制 backend/src、backend/pom.xml 与 fixtures/v0.1 下 report.mp4、paper-v1.pdf，保持相对结构。使用 [测试夹具](SerialBaselineTest.java)，日志见 [原始数据](baseline.txt)。

```powershell
Copy-Item docs/learn/v1.1/SerialBaselineTest.java .local/v11/backend/src/test/java/com/scholarvision/
Set-Location .local/v11/backend
mvn -o "-Dtest=SerialBaselineTest" "-Dspring.config.additional-location=file:../../application.properties,file:../../minio10/gate.properties" "-Dscholarvision.backend=minio" "-Dscholarvision.storage=../work" test
```

## Step 3 · 源码核对

以下路径相对 backend/src/main/java/com/scholarvision。

- service/ReportService.java:75–92 在总控线程按 userId 查归属并读文件。generate:106–134 依次调用 audio.extract、asr.transcribe、pdf.extract，最后统一写 Report。两路只需路径，无需用户身份或共享可变 Report。service/ReportTimings.java:12–27 的 LinkedHashMap 由同一任务共享，直接并行写没有同步保证。
- storage/FileStorageService.java:158、177、271–286、331 的 Work 按任务建 analysis-* 目录。MinIO 下载为 video.mp4 和 paper.pdf。media/AudioExtractor.java:39 读视频写 audio.wav，ASR 读 WAV。media/PdfTextExtractor.java:14–27 只读 PDF，文档和文本缓冲为局部变量。同名文件跨任务隔离，Work.close 会删除目录，分支未退出时不能提前关闭。
- service/AnalysisTaskService.java:48–50 登记事务提交后投递，解析不在事务中。service/MaterialService.java:218–231 的 saveReport 在同一事务内写报告并更新成功状态。
- 关键风险（静态推断，未注入故障）：AnalysisTaskService.java:87 在总控线程调用 ModelCalls.inTask。若另一个工作线程执行 client/mock/MockAsrClient.java:44，client/ModelCalls.java:11–24 的普通 ThreadLocal 取不到原计数器，回退到请求作用域代理。后台没有 HTTP 请求，recordAsr 可能抛出 ScopeNotActiveException。Step 2 替换了 ASR，不能验证该异常。

预测题：把 ASR 移入子线程后，为什么即使文件齐全也可能在读取 WAV 前失败？
