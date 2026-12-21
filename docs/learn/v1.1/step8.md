# V1.1 Step 8 · 性能与故障复测

2026-12-21 · Codex · 同机隔离复测。每版单任务与四并发各跑三轮，分别取单条完成时延、整批最后一条完成时延的中位数。旧版使用 295426e，两个版本均使用 [同一夹具](ParallelBaselineTest.java)。本表与 [Step 2](step2-3.md) 单轮记录分开。

|指标|V1.0|V1.1|差异|证据|
|---|---:|---:|---:|---|
|单任务中位数|6081 ms|4086 ms|降低 32.8%|[旧版](serial-repeat.txt) / [新版](parallel.txt) n=1|
|四并发整批中位数|12103 ms|8105 ms|降低 33.0%|同上 n=4|
|四并发每分钟成功数折算|19.83|29.61|增加 9.78|240000 除以整批毫秒数|
|两路重叠中位数|0 ms|2007 ms|增加 2007 ms|各 15 个 overlap|
|单任务 / 四并发活跃线程峰值|1 / 2|3 / 6|增加 2 / 4|阶段入口采样两个业务池的 activeCount|
|完成 / 拒绝|15 / 0|15 / 0|无变化|每版语音、PDF、生成各 15 次|

**解释**　取音直接返回，转写、PDF 和生成分别模拟 3、2、1 秒。新版 15 条均重叠 2000～2015 ms，生成都在两路结束后开始。单任务第三轮从 66 ms 开始，PDF 在 2073 ms 完成，转写在 3075 ms 完成，生成占 3076～4079 ms，4086 ms 写入成功。时间取自 JVM 单调时钟和 MySQL finished_at，存在取时误差。两版测试期间本机也有其他回归测试。短批次折算不能证明持续吞吐或 CPU 密集场景下的收益。

**真实媒体**　[原始记录](real.txt) 与 [夹具](RealSampleTest.java)。report.mp4 的 ffprobe 和 FFmpeg 合计 163.3 ms，paper-v1.pdf 的 PDFBox 用时 55.9 ms，重叠约 55.9 ms。提交至数据库成功 239 ms，报告可读。仅一次，ASR 和 LLM 仍为本地模拟。Step 1 使用额外等待闸门，不能直接对比真实媒体加速比。

## 故障与收尾

[任务接口测试](../../../backend/src/test/java/com/scholarvision/AnalysisTaskApiTest.java) · [超时与双路失败测试](../../../backend/src/test/java/com/scholarvision/service/MaterialParserTest.java) · [故障输出](faults.txt)

|注入条件|观察|
|---|---|
|在解析入口使用损坏的 PDF 字节|真实 PDFBox 失败，任务 FAILED，报告和 LLM 调用均为 0|
|ASR 时限 1000 ms，中断后继续持有 WAV|释放前任务仍为 RUNNING，WAV 存在。放行后 FAILED，WAV 删除，报告和 LLM 调用均为 0|
|占满 4 个解析线程和 3 个等待位|首分支入队，第二路被拒。任务 FAILED，释放队列后未调用 ASR，报告和 LLM 调用均为 0|
|占满 2 个总控线程和 3 个等待位|第六条返回 503，状态 REJECTED，前五条各生成一次|
|整体时限 600 ms，取音阻塞、PDF 已失败|取音退出后才返回，同时保留超时和 PDF 错误|

## 复现

按 [Step 6](step6.md) 配置服务与运行后端测试。在 .local/v11bench 下分别建立 backend（旧版）、current（新版），各放相应的 src 和 pom.xml。把 fixtures/v0.1 下的两个样本复制到 .local/v11bench/fixtures/v0.1。不要覆盖主工作区。

```powershell
foreach ($version in 'backend','current') {
    Copy-Item docs/learn/v1.1/ParallelBaselineTest.java ".local/v11bench/$version/src/test/java/com/scholarvision/"
    Push-Location ".local/v11bench/$version"
    try {
        mvn -o '-Dtest=ParallelBaselineTest' '-Dspring.config.additional-location=file:../../application.properties,file:../../minio10/gate.properties' '-Dscholarvision.backend=minio' '-Dscholarvision.storage=../work' test
    } finally {
        Pop-Location
    }
}
```

后端全量 47/47、MinIO 配置专项 12/12（含重复用例）、BenchmarkIT 冒烟 1/1 通过。若分支无重叠、重复生成或提前删除文件，回 Step 6。若业务线程增量超过机器资源预算，回 Step 5。
