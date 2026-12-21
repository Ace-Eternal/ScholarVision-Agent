# V1.0 Step 1 · 浏览器何时收到报告

基线为 V0.5a（3fbfbc1）。按 [V0.5a 运行说明](../v0.5a/step6.md) 准备本机数据库、Redis 和私有 MinIO。使用 JDK 21、Node.js 24、FFmpeg 和 ffprobe。后端设置 `SERVER_PORT=19701`、`SV_MOCK_DELAY_MS=5000`，使用独立存储目录。前端在 frontend 目录执行 `SV_API_PORT=19701 npm run dev -- --port 19702 --strictPort`。

打开本机 19702 端口的资料库，注册测试账号并登录。上传 [report.mp4](../../../fixtures/v0.1/report.mp4) 和 [paper-v1.pdf](../../../fixtures/v0.1/paper-v1.pdf)，刷新后各选一份。输入“基线提高了多少个百分点？”，点击“使用已选资料分析”。

在 Network 筛选 `from-materials`，查看 Timing 中的等待时间和响应结束时间。调试后端时，在 [ReportService.generate 第 115 行](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L115) 设置断点，观察当前线程和浏览器请求状态。测量时关闭断点。

```mermaid
sequenceDiagram
    participant B as 浏览器
    participant C as MaterialController
    participant S as ReportService
    participant M as 本地模型
    participant D as MySQL
    B->>C: POST /api/reports/from-materials
    C->>S: fromMaterials
    S->>S: 校验归属、读取原件、提取音频
    S->>M: ASR 转写
    M-->>S: 样本转写稿
    S->>S: 提取 PDF 文本并构造提示词
    S->>M: llm.generate
    Note over B,M: 浏览器等待响应，Undertow 工作线程等待 5 秒
    M-->>S: 模拟回答
    S->>D: saveReport
    D-->>S: 保存完成
    S-->>C: ReportDetailVO
    C-->>B: HTTP 201
    B->>B: 展示已保存报告
```

首次完整观测以浏览器请求发起为零点。首字节 5132.73 ms，响应结束 5133.75 ms，自动化脚本在 5146.79 ms 时确认报告 #2 可见。历史详情读取成功。ASR 和 LLM 各调用一次。约第 2 秒采样，`XNIO-1 task-2` 在 `MockLlmClient.generate` 中处于 `TIMED_WAITING`。本地模型返回提示词长度回执。

自动复测需要 Node.js 可加载 Playwright，并已安装对应 Chromium。可用 `CHROMIUM_PATH` 指定浏览器可执行文件。在仓库根目录执行 `node frontend/observe-sync.cjs`。脚本注册新账号，验证提交、页面展示和历史详情。需要观察线程时，在请求等待期间另开终端执行 `jcmd <后端进程号> Thread.print`。
