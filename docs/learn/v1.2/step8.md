# V1.2 Step 8 · 排队任务恢复与投递失败

2026-12-22，隔离库与私有桶 sv1283c56bb35，Redis 19579，后端 19718，RocketMQ 5.3.2，独立 Compose 项目 sv128，Topic analysis-sv128，消费者组 sv128-worker。沿用 Step 2 的 report.mp4、paper-v1.pdf 和 20 个问题，两个并发执行线程，模拟 ASR 延迟 30 秒。时间记录使用 UTC。

| 观察项 | V1.1 旧版 | V1.2 当前 | 差异 | 证据 |
|---|---|---|---|---|
| 提交 | 20 个受理，0 个拒绝 | 20 个 HTTP 202，0 个拒绝 | 输入逐项一致 | [旧版](step8/v11.tsv) · [本次回执](step8/receipts.jsonl) |
| 中断条件 | 2 条 RUNNING、18 条 QUEUED 时终止 JVM | 消费者离线，20 条 QUEUED，重启后仍暂停 | 本次检验尚未领取的消息 | [暂停时](step8/paused.tsv) · [重启后](step8/restarted.tsv) |
| 恢复后 40 秒 | 成功 0、执行状态 2、排队 18，线程池空闲 | 成功 2、执行中 2、排队 16 | 任务 1、3 已完成 | [任务时间](step8/tasks.tsv) |
| 各自观察结束 | 40 秒内报告 0，重启后无新增模型调用 | 20 份不同报告，模拟 ASR 和 LLM 各 20 次 | 20 条均成功，各调用一次 | [按编号核对](step8/tasks.tsv) · [调用记录](step8/calls.tsv) |
| 消息积压 | 本地等待队列在重启后为空 | 重启前后积压都是 20，恢复后降至 0 | Broker 仍保留待消费消息 | [进度采样](step8/offsets.tsv) |

## 计时与核对方式

先启动空消费者组，再关闭消费并提交任务。保持消费关闭重启应用，核对 20 条记录。重新启用消费的应用于 06:31:18.215715 就绪，以此为计时起点。最后一条任务的 finished_at 为 06:36:21.665361，经过 303.45 秒。这个字段在事务内写入。Broker 四个队列的最大位点之和减去该组消费位点之和，在第 303.91 秒仍为 2，第 304.94 秒首次观测为 0。采样包含执行中且尚未提交消费进度的消息。

用 taskId 和消息编号匹配发送与消费日志。隔离测量程序给每个任务的 ModelCalls 实例分配编号，在真实调用模拟客户端前记录编号。通过 LLM 输入中的唯一问题关联任务和同一计数器的 ASR 调用。报告按 analysis_tasks.report_id 关联 reports.id，另查报告总数。两次实验的故障时机和总观察时长不同，未验证 RUNNING 任务自动接管。

## Broker 离线样本 · V1.3 基线

保持应用和 NameServer 在线。06:36:39.509516 确认测试 Broker 退出后提交任务 21。MySQL 已登记，客户端记录 No route info of this topic，接口返回 HTTP 503 和 ANALYSIS_SEND_UNKNOWN。任务处于 QUEUED，started_at、finished_at、report_id 均为空。[停机快照](step8/fault.tsv)

06:36:39.919601 重新启动 Broker。45.44 秒后采样，消息总位点和消费位点仍为 20，积压为 0。48.67 秒后复查数据库，任务 21 未启动，报告总数仍为 20。此次没有第 21 条消息进入 Topic，也没有自动补发。参考[故障后快照](step8/after.tsv)、[发送与消费日志](step8/messages.txt)、[接口响应与时间线](step8/events.txt)和[初始、暂停及恢复后位点](step8/checkpoints.txt)。位点文件各列依次为 DATA、UTC 时间、Broker 总位点、消费总位点、差值。

- **Step 6 待核对**。未返回 202 符合预期。此次无路由发生在发送前，客户端 5.3.2 对应异常码 10005。实现将所有 MQClientException 归为结果未知，未满足 Step 5 对明确未发送时标记 REJECTED 的要求。真正的确认超时未测。
- **V1.3 补发基线**。任务已登记、Broker 恢复、积压为零，但任务未完成。后续需要按任务编号核实补发及最终结果。此次没有修改实现或手动补发。

专用后端、Broker 与 NameServer 已停止。原始快照和测量程序保存在本机 `.local/v128/`。未测试付费模型、真实 ACK 丢失和持续吞吐。
