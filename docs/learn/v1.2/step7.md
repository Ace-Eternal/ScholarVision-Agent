# V1.2 Step 7 · 从提交到消费确认

1. V1.1 基线 4024b37 的 AnalysisTaskService 第 50 行使用 `pool.execute(() -> run(id))`。[当前提交入口](../../../backend/src/main/java/com/scholarvision/service/AnalysisTaskService.java#L57) 提交登记事务后构造 [AnalysisMessage](../../../backend/src/main/java/com/scholarvision/service/AnalysisMessage.java#L3)，第 71 行同步发送，第 73 行检查 SEND_OK。
2. [监听入口](../../../backend/src/main/java/com/scholarvision/service/AnalysisQueue.java#L48) 每次读取一条消息。[consume](../../../backend/src/main/java/com/scholarvision/service/AnalysisTaskService.java#L98) 核对任务、判断已完成状态并竞争领取。领取成功后，消费线程同步等待分析完成。
3. [保存事务](../../../backend/src/main/java/com/scholarvision/service/MaterialService.java#L218) 共同提交报告与成功状态。在 [AnalysisQueue 第 54 行](../../../backend/src/main/java/com/scholarvision/service/AnalysisQueue.java#L54) 对消费线程设置断点。查看 task.taskId()、message.getMsgId() 和 done。此时 done 为 true 表示业务成功，监听器还未返回 CONSUME_SUCCESS。

## 跟踪一条消息

在 [Step 8 日志](step8/messages.txt) 搜索 `FD001234FFFF0000000000000000001024302C854DC56F4308480000`，发送和消费都对应任务 1。[逐条记录](step8/tasks.tsv) 显示该任务关联报告 2。日志记录监听器准备返回的结果，Broker 进度另查[位点采样](step8/offsets.tsv)。

```sql
SELECT t.id, t.status, t.report_id, r.analysis_mode
FROM analysis_tasks t LEFT JOIN reports r ON r.id = t.report_id
WHERE t.id IN (1, 21);
```

## 异常如何传递

本项目使用 RocketMQ 5.3.2 的 MessageListenerConcurrently。监听器捕获解析和运行时异常后返回 RECONSUME_LATER，业务方法返回 false 也走同一分支。若忽略 false 并返回成功，客户端将按成功处理。生产者设置的发送失败重试次数 0 不控制消费重试。项目未显式指定消费重试上限。
