# V1.0 Step 7 · 从提交追到结果

2026-12-21 · Codex · 对照 main 的 29611fe，含新增文件。以下行号对应本次实现。

## 先预测

假设登记任务的事务尚未提交，后台线程已经开始按编号抢任务。它会读到什么？如果它先退出，谁来重新投递？

<details>
<summary>展开核对事务与投递顺序</summary>

另一个连接普通查询看不到未提交的新行。这里实际先做条件 UPDATE，InnoDB 也可能让它等待写锁，提交后继续，回滚后匹配不到行。不能把这类竞争简单理解为必然查不到。若工作线程退出，当前版本没有补偿器。

对照 [AnalysisTaskService.submit](../../../backend/src/main/java/com/scholarvision/service/AnalysisTaskService.java#L43)。

1. 第 44～46 行校验问题与两份资料的归属。
2. 第 48 行进入 TransactionTemplate。第 62～76 行 register 插入 user_id、video_id、paper_id、question、QUEUED，取得自增 id。获得 id 时仍在事务内。
3. 当前 Controller 没有外围事务。回调返回后，模板先提交再返回 id，提交异常不会走到投递。将来若给外层加事务，需要重新检查这个前提。
4. 第 50 行只把任务编号交给独立线程池。工作线程可以先于 HTTP 响应开始执行。
5. 第 51～58 行处理拒绝，将 QUEUED 改为 REJECTED，写入原因和结束时间，返回 503。第 59 行只在投递成功后返回编号。

</details>

## Git 差异中的三处入口

| 位置 | 之前 | 现在 | 对应测试 |
|---|---|---|---|
| [MaterialController](../../../backend/src/main/java/com/scholarvision/controller/MaterialController.java#L75) | analyze 等 fromMaterials 返回完整报告 | submit 从 Principal 取 userId，接收 videoId、paperId、question，返回 202 和 taskId。旧接口仍可对照 | acceptsBeforeModelReturnsAndRestrictsOwnership、rejectsSixthWithoutLeavingPhantomQueue |
| [AnalysisTaskService.run](../../../backend/src/main/java/com/scholarvision/service/AnalysisTaskService.java#L78) | HTTP 线程直接调用 generate | analysis-1 或 analysis-2 先以 QUEUED 为条件写 RUNNING、started_at，重读输入，调用 [fromMaterials](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L73)。[saveReport](../../../backend/src/main/java/com/scholarvision/service/MaterialService.java#L220) 在同一事务插入报告、回填 report_id、SUCCEEDED 和 finished_at。失败写 FAILED 和 error_message | recordsFailureWithoutCreatingReport、lostExecutionClaimRollsBackReportAndCannotRunTwice |
| [MaterialLibrary.submit](../../../frontend/src/components/MaterialLibrary.vue#L177) | await analyze 一次赋值 report | submitAnalysis 后按 taskId 调 getAnalysis，读取 status，排队或执行时隔两秒继续。成功用 reportId 调 getReport，失败显示 errorMessage，终态或离开页面停止 | [资料库异步分析：受理、轮询、报告、失败、繁忙及离开页面](../../../frontend/analysis-tasks.test.cjs) |

**断点练习**　在 [run 第 79 行](../../../backend/src/main/java/com/scholarvision/service/AnalysisTaskService.java#L79) 只挂起当前线程。观察线程名和 id，此时另一个连接已能查到任务。继续运行后观察同一行的 report_id。若挂起整个 JVM，页面的轮询请求也会被暂停。
