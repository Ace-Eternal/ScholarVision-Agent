# 从一次 HTTP 请求理解性能与 Java 并发

2026-12-20 · Codex · [复习卡](README.md) · [工程实践](practice.md) · [问答](interview.md)

## 1. 先确定秒表从哪里开始

V0.1 观察到一次点击至自动化检测到保存成功用了 499.50 ms，浏览器中的 POST 用了 422.71 ms。两者相差 76.79 ms，里面有客户端准备、调度、更新和检测开销，不能全归到渲染，更不能拿 499.50 ms 当模型耗时。视频长 70 秒表示内容时长，Prompt 的 792 是字符数，二者都不是推理速度或 Token 数。

| 边界 | 包含什么 | 在哪里看 |
|---|---|---|
| 点击到看见结果 | 交互、请求和 UI 更新，自动化还有检测延迟 | 浏览器、F12 Network → Fetch/XHR |
| HTTP RT | 客户端发出至收完响应，浏览器开发环境还会走 Vite 代理 | [前端 API](../../../frontend/src/api/report.ts)、实验客户端的 httpMs |
| Controller | 处理 multipart 表单，校验 video、paper、question 后调用服务 | [ReportController.upload](../../../backend/src/main/java/com/scholarvision/controller/ReportController.java) |
| Service | 问题与文件校验、保存、分析、写库、组装结果和异常清理 | [ReportService.createReport 与 generate](../../../backend/src/main/java/com/scholarvision/service/ReportService.java) |
| 模型调用 | 调用方法到返回或异常的经过时间，包含等待 | [MockLlmClient.generate](../../../backend/src/main/java/com/scholarvision/client/mock/MockLlmClient.java) |

Controller 执行前可能已解析表单，返回 Java 对象后还要序列化 JSON。HTTP 包含 Service，Service 包含 LLM，三者不可相加。要看模型以外的耗时，先对**同一请求**计算 httpMs − llmMs，再汇总。两个中位数之差不一定等于差值的中位数。

### 源码读法

成功路径按下表从上到下执行，serviceMs 包住全部阶段。失败阶段仍可有耗时，未到达的阶段为 null。

| 字段 | 对应调用 | 阅读重点 |
|---|---|---|
| storageMs | storage.save | 文件写入与路径分配 |
| audioExtractMs | audio.extract | [AudioExtractor](../../../backend/src/main/java/com/scholarvision/media/AudioExtractor.java) 调用 ffprobe、FFmpeg，父进程中的请求线程通过 waitFor 等待子进程 |
| asrMs | asr.transcribe | [MockAsrClient](../../../backend/src/main/java/com/scholarvision/client/mock/MockAsrClient.java) 校验 PCM 摘要并读预设转写，未做真实识别 |
| pdfExtractMs | pdf.extract | [PDFBox 解析](../../../backend/src/main/java/com/scholarvision/media/PdfTextExtractor.java)实际提取文本 |
| promptBuildMs | ReportPrompt.build | 把转写、论文、问题放入[模板](../../../backend/src/main/java/com/scholarvision/service/ReportPrompt.java) |
| llmMs | llm.generate | 进程内等待与模拟回执，无远程推理 |
| dbInsertMs | mapper.insert | MyBatis-Plus 调用返回前的经过时间，无法单独分离 MySQL 内部提交成本 |

POST /api/reports 成功返回 201。GET 列表走 selectList，GET 详情走 selectById，查看历史不重新推理。输入校验错误、ASR 失败、LLM 空白都可能没有报告行。若数据库连接在提交途中中断，客户端看到的失败不能证明写入一定失败，需核查数据库。不能把所有异常都当成可以安全重做。

## 2. Java 如何留住失败耗时

见 [ReportTimings](../../../backend/src/main/java/com/scholarvision/service/ReportTimings.java)。以大模型调用为例。

```java
String answer = timings.measure("llmMs", () -> llm.generate(prompt));
```

- 泛型 `<T>` 让同一个计时方法能返回 String、Path 或装箱后的数值。Supplier<T> 是无参数、有返回值的函数式接口。Lambda 把动作交进去，等开始计时后才由 action.get() 执行。
- System.nanoTime() 适合算同一 JVM 内的间隔，不能作为日期或跨进程时间戳。差值除以 1_000_000.0 得毫秒，避免整数截断。纳秒是单位，不保证纳秒精度。
- try 包住执行，catch 用于处理异常，throw 抛出异常，throws 写在方法声明上。只用 catch 再 throw 会跳过后续普通语句。finally 在正常返回和异常传播时完成计时，避免在其中 return 或抛新异常盖住原异常。强制终止 JVM 时不能指望 finally 持久化。
- LinkedHashMap 保留列顺序，snapshot 返回副本。0 表示测得零或显示精度下为零，null 表示没执行。ASR 返回空串时有 asrMs，后续 pdfExtractMs、llmMs、dbInsertMs 为空。

### 哪些状态应该共享？

[ModelCalls](../../../backend/src/main/java/com/scholarvision/client/ModelCalls.java) 与 ReportTimings 都用 Spring 的 @RequestScope。单例 Service 注入作用域代理，实际操作当前请求的对象。请求 A 的计数不进入 B。未来若交给后台线程，应显式传 taskId 和必要上下文，不依赖已经结束的 HTTP 请求作用域。

[MockScenario](../../../backend/src/main/java/com/scholarvision/client/mock/MockScenario.java) 用 enum 固定五种场景，@Value 读取配置。首调状态需要跨请求保留。实际实现用 **AtomicBoolean**，first.getAndSet(false) 原子返回旧值并改为 false，只有一次能拿到 true。ASR 和 LLM 各自独立，重建实验上下文后重置。它只保证当前实例的首调行为，跨进程需要另外协调。

## 3. 性能指标怎么计算

| 名词 | 分子、分母或定义 | 常见误读 |
|---|---|---|
| RT / 延迟 | 一次操作起止间隔，通常用毫秒 | 不标起止边界 |
| 并发量 | 某时刻仍在系统中的请求数量 | 混同在线人数、连接数或最大线程数 |
| 吞吐量 | 窗口内完成量 ÷ 窗口长度 | 混用接收数和完成数 |
| QPS / RPS | 每秒查询数 / HTTP 请求数，说明是否计失败 | 轮询增多使 RPS 升高，不代表报告生成更多 |
| TPS | 每秒完成的事务数，先定义业务事务或数据库事务 | 一次业务可能包含多个请求 |
| 成功率 | 成功次数 ÷ 同口径全部尝试次数 | 只用成功报告行数推分母 |

例如 10 秒里完成 100 次“创建、查列表、查详情”，每次 3 个请求，得到 30 RPS、10 个业务事务/秒。若只有一个请求 1 秒完成，无法推出服务器容量。

**Little 定律**　稳定系统、相同边界和足够长的观察窗口下，平均在途数 L = 平均吞吐率 λ × 平均停留时间 W。若 L = 100，W 从 2 秒降到 0.5 秒，λ 从 50 增至 200 次/秒。若 L 包含排队请求，W 也必须包含排队时间。以 P95 代替均值、以线程池容量代替实际 L 都不成立。

**调用尝试与业务结果**　模型入口先计数，再执行，抛异常也算尝试。总尝试等于首次尝试加重试。单个 HTTP 请求里 LLM 连败两次、第三次成功，业务可以成功 100%，LLM 尝试成功率只有 1/3。当前版本无自动重试。请求总数应从客户端或入口记录，模型尝试从调用处记录，报告从数据库核对，实际费用从供应商用量记录核对。四者分别回答不同问题。

## 4. 如何读分布和设计实验

- 均值反映总耗时分摊。P50 是中位数，偶数样本取中间两项平均。最近秩法以排序后第 ⌈p×n⌉ 项解释 P90、P95、P99，工具的插值规则可能不同。五个点的 P95 和 P99 均取最大值，不能据此承诺长尾。
- 成功与失败可分组看分布，同时保留整体。两次成功 1、2 秒，另一次超时 30 秒，成功均值 1.5 秒，全体均值 11 秒，成功率 2/3。只看成功样本会漏掉最长等待。
- JVM 运行字节码，热点代码可能经过 JIT 编译。类加载、延迟初始化、HikariCP 建连、PDFBox 初始化、文件缓存均可能影响首轮。冷启动和稳定性能分开记录，预热一次不保证稳定。需要归因时看连续窗口，增加轮次并交换组序。
- 控制变量时固定样本内容、问题、环境、并发、预热和计数重置规则。串行试验回答单次延迟变化，两路并发检查隔离。容量测试才需要按目标负载持续施压、观察队列及资源。JMeter、k6、Gatling 是可选工具，本版没有使用。

## 5. 同步、异步、阻塞、非阻塞

同步与异步描述调用方如何取得结果。阻塞与非阻塞描述等待期间执行线程能否做别的工作。Spring @Async 能把同步调用移到另一个线程，后台线程仍可能阻塞。WebClient 只有在链路保留非阻塞处理时才有相应收益。

当前 Undertow 可复用多个工作线程并发处理请求。单个请求内的文件、ASR、PDF、LLM 和数据库操作串行。Thread.sleep 会让线程限时等待，仍占工作名额。捕获 InterruptedException 后，模拟客户端恢复中断标记并抛业务异常。真实网络等待也可能表现为低 CPU、高延迟。

算例中 10 个工作名额同时面对 100 个请求，每份 5 秒且允许排队，前 10 人第 5 秒完成，最后 10 人第 45 秒开始、第 50 秒结束。把 HTTP 改成快速返回任务号，若后台能力不变，每秒仍只完成 2 份。优化验收应分别记录受理、排队、执行和最终完成时间。

更多练习见[面试题与课堂练习](interview.md)。项目依据见[复跑说明](../../v0.2-benchmark.md)和[验收记录](../../../verification.md)。
