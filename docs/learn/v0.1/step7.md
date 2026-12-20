# Step 7 · 从分析按钮到 MySQL

2026-12-20 · Codex · 代码基线 7683b14

## 先读三处

**1. 何时提交与刷新**　[ReportForm.vue](../../../frontend/src/components/ReportForm.vue#L27) 的 submit 在禁用表单前创建 FormData，成功拿到报告编号后才通知父组件。

```ts
const data = new FormData(event.currentTarget as HTMLFormElement)
if (!question.value.trim()) {
  error.value = '请输入分析问题'
  return
}
busy.value = true
try {
  preview.value = await createReport(data)
  emit('created', preview.value.id)
```

**2. 模型看到哪些材料**　[ReportService.java](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L65) 接收 PDFBox 返回的正文，检查合计长度，随后发起一次本地调用。

```java
String text = pdf.extract(document);
if (transcript.length() + text.length() > 20000) {
    throw new BusinessException(UNPROCESSABLE_ENTITY, "MATERIAL_TOO_LONG", "转写和论文合计超过 20000 字符");
}
String prompt = ReportPrompt.build(transcript, text, question);
String answer = llm.generate(prompt);
```

**3. 何时产生报告编号**　[ReportService.java](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L84) 在校验回答并组装 12 列实体后才写库。Report.id 使用 IdType.AUTO，插入成功后主键回填，控制器返回 201。

```java
report.analysisMode = "MOCK";
report.createdAt = LocalDateTime.now().withNano(0);
if (mapper.insert(report) != 1) {
    throw new BusinessException(INTERNAL_SERVER_ERROR, "DATABASE_ERROR", "报告写入失败");
}
return ReportDetailVO.from(report, seconds, prompt, calls.snapshot());
```

## 沿请求查找文件

前端路径相对 frontend/src，Java 路径相对 backend/src/main/java/com/scholarvision。

| 位置 | 跟踪内容 |
|---|---|
| components/ReportForm.vue → api/report.ts | submit → createReport，POST /api/reports，三个字段 video、paper、question |
| controller/ReportController.java | upload 检查文件份数，调用 service/ReportService.java 的 createReport |
| storage/FileStorageService.java | save 建立日期和 UUID 目录，原件命名为 video.mp4、paper.pdf |
| media/AudioExtractor.java | extract → run 启动本机 ffprobe、FFmpeg，首条音轨输出 audio.wav |
| client/mock/MockAsrClient.java | transcribe 在入口计数，按 PCM 摘要匹配 resources/mock/report.txt。无匹配返回 422，LLM 不会执行 |
| media/PdfTextExtractor.java | extract 逐页读取 PDFBox 文本。失败时已有一次 ASR 尝试 |
| service/ReportPrompt.java → client/mock/MockLlmClient.java | build 拼接全文和问题，generate 只返回字符数回执。两版字数相同，回执相同属预期，须对照 prompt |
| client/ModelCalls.java | 请求作用域，snapshot 返回本次尝试次数。application.yml 中 SV_MOCK_FAIL_ASR、SV_MOCK_FAIL_LLM、SV_MOCK_DELAY_MS 控制失败与延迟。只注册本地实现，没有外部模型网络调用 |
| mapper/ReportMapper.java → entity/Report.java | 继承 BaseMapper，insert 对应 database/schema.sql 中的 reports 表。可在 MySQL 运行 SELECT id, paper_name, analysis_mode FROM scholarvision.reports ORDER BY id DESC; |
| App.vue → components/ReportHistory.vue | created 更新键，重新挂载列表并触发 refresh。listReports 仅查询摘要，toggleDetail → getReport → ReportController.detail → ReportService.getReport → selectById |
| components/ReportResult.vue | 展示数据库原回答。历史提示词按当前模板重建，历史时长为空，两项计数均为 0 |

## 三个断点与换版练习

用 JDK 21 在 IDE 调试 ScholarVisionApplication，工作目录选 backend。已有服务占用 8080 时，可另设调试端口并从 README 的 curl 命令直接请求该端口。选择 report.mp4，问题固定为“视频与论文是否一致？”。

| ReportService.java 行号 | 执行到本行时观察 |
|---|---|
| 61 | seconds 为 70.0，wav 指向本次独立目录。此时尚未调用 ASR |
| 69 | 首选断点。text 包含总题量 100 和表格数据，transcript 中有“八十四道题”。单步执行后展开 prompt |
| 86 | report.id 仍为空，answer 明确标为模拟，calls.snapshot() 为 1/1。单步越过 insert 后查看自增 ID |

把 paper-v1.pdf 换成 paper-v2.pdf，先预测哪个业务文本变量最早显示 82，再继续运行。

<details>
<summary>展开核对</summary>

PDF 原件已在请求时变化。服务中最先体现数字差异的是第 65 行返回的 text，随后是 prompt 和 report.paperText。转写稿保持相同。两次真实浏览器验证的论文文本均为 388 字符，全文仅有 84→82 一处变化。

</details>

## 只读核查

核查 Git 已跟踪差异和未跟踪清单，业务源码均已纳入本地版本。检查业务日志调用点和本轮构建、服务运行日志，未发现凭据、整段演讲、论文或完整提示词输出。FileStorageService 在保存或清理失败时会记录目录及异常，分享日志前留意本机路径。该核查覆盖本次运行和默认日志配置。真实语音识别和语义正确性仍未验证。
