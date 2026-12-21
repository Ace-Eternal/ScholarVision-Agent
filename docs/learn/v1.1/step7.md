# V1.1 Step 7 · 一个断点看汇合

2026-12-21 · Codex · 对照 295426e，含新增文件。

1. [提交与等待](../../../backend/src/main/java/com/scholarvision/service/MaterialParser.java#L57)　实测 analysis-1 提交后在 get 等待，parse-1 取音转写，parse-2 读 PDF。线程编号随调度变化。
2. [生成](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L98)　两路成功，analysis-1 才拼接提示并调用一次 LLM。
3. [失败与清理](../../../backend/src/main/java/com/scholarvision/service/MaterialParser.java#L60)　总控取消未完成任务，等读文件的代码退出，再由 [Work.close](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java#L331) 清理。

**断点**　在 [双闸门测试第 115 行](../../../backend/src/test/java/com/scholarvision/AnalysisTaskApiTest.java#L115) 加日志断点，关闭 Suspend，输出 paperDone.getCount() 和 release.getCount()。预期为 0 和 1，PDF 已取完文本，ASR 仍等放行，LLM 调用为零。测试的 ASR 时限只有 1 秒。闸门验证先后关系，固定 sleep 会受机器负载影响。实测线程见 [小样本](real.txt)。
