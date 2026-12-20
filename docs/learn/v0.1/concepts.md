# 一次分析请求里的技术知识

2026-12-20 · Codex · [学习目录](../README.md) · [工程实践](practice.md)

拿同一段演讲分别配两版论文。第二版只把 84 改成 82，网页上的模拟回执却可能完全相同。要判断系统是否真的读了新版，需要知道每个环节接收什么、产生什么、在哪里执行。

## 1. 从浏览器到 Java

```mermaid
sequenceDiagram
    participant B as 浏览器
    participant S as Spring Boot
    participant F as 本地媒体进程
    participant D as MySQL
    B->>S: POST /api/reports，经 Vite 转发
    S->>S: 校验，按日期和 UUID 保存文件
    S->>F: ffprobe 检测，FFmpeg 提取
    F-->>S: 媒体信息与 WAV 文件
    S->>S: 模拟 ASR、PDFBox、拼接提示词、模拟 LLM
    S->>D: INSERT reports
    D-->>S: 回填自增 ID
    S-->>B: 201 和 JSON 详情
    B->>S: GET /api/reports
    S->>D: SELECT 摘要
    S-->>B: 200 和历史列表
```

**浏览器、开发服务器与后端各做什么？** Vue 组件在浏览器中处理交互，TypeScript 在开发和构建时检查类型，Axios 发 HTTP 请求。Node.js 运行 Vite 开发服务器。[Vite 配置](../../../frontend/vite.config.ts)将 5173 上的 /api 转发给 8080。协议、主机或端口不同就可能跨源。开发代理使浏览器能按同源路径请求，生产部署仍需配置转发或跨域规则。

**一次上传如何容纳三种输入？** [ReportForm.vue](../../../frontend/src/components/ReportForm.vue) 先构造 FormData，再切换 busy。禁用的表单控件不会被 FormData 自动收集，颠倒顺序可能漏传。文件内容和问题分别放在 video、paper、question 三个分段里。让浏览器生成 multipart/form-data 的 boundary，服务端才能拆开各段。参阅 [MDN FormData](https://developer.mozilla.org/en-US/docs/Web/API/XMLHttpRequest_API/Using_FormData_Objects)。

**请求到达后**，Undertow 接收连接，Spring MVC 的 DispatcherServlet 找到对应处理方法。[ReportController](../../../backend/src/main/java/com/scholarvision/controller/ReportController.java) 从 MultipartHttpServletRequest 读取文件列表，检查是否重复提交，再把单个 MultipartFile 交给业务层。JSON 响应由框架序列化。JavaScript 的 await 暂停当前异步函数，页面仍可更新加载状态。

| HTTP 结果 | 如何理解 | 本项目例子 |
|---|---|---|
| 200 / 201 | 成功读取 / 成功创建 | 空列表也是成功；创建要拿到数据库 ID |
| 400 / 404 | 请求参数问题 / 资源不存在 | 空问题、非法编号 / 合法编号查无记录 |
| 413 / 415 / 422 | 过大 / 不支持的类型 / 内容无法按要求处理 | 超限、扩展名不符、无音轨 |
| 500 / 502 / 504 | 内部失败 / 上游失败 / 超时 | 数据库异常、模拟服务失败、媒体进程超时 |

常见做法是用 HTTP 状态表达大类、稳定的业务 code 表达原因、message 给人阅读。本项目还返回调用次数。具体映射见[全局异常处理器](../../../backend/src/main/java/com/scholarvision/exception/GlobalExceptionHandler.java)，通用语义见 [RFC 9110](https://www.rfc-editor.org/rfc/rfc9110.html)。

## 2. 分层、对象与 Spring

| 角色 | 项目落点 | 变化时主要改哪里 |
|---|---|---|
| Controller | upload、detail | 参数名、份数、响应状态 |
| Service | [ReportService.createReport](../../../backend/src/main/java/com/scholarvision/service/ReportService.java) | 业务顺序、失败终止、保存条件 |
| 技术组件 | 存储、媒体工具、模型客户端 | 更换存储介质、解析器或模型供应商 |
| Mapper / DAO | ReportMapper 继承 BaseMapper | 查询投影、条件、数据库交互 |
| Entity | Report | 表字段与 Java 属性的映射 |
| DTO / VO | ReportListVO、ReportDetailVO | 跨层传输或页面所需的数据形状 |

DTO 是数据传输对象的通称，VO 在这里指展示对象。很多项目也用 Response 命名。当前上传入口直接接收 multipart 请求；无需为每层机械复制全部属性。把职责放在一起的判断标准是它们是否经常因同一原因变化。比如首页改版不应要求重写音频解码。

**IoC、Bean 与 DI**　Spring 容器管理的对象叫 Bean。控制反转让容器负责组装对象，依赖注入是实现方式之一。ReportService 在构造器声明 AsrClient 和 LlmClient，Spring 提供具体实例。接口适合有替换需求的边界，单一业务实现可以直接用类。参考 [Spring 依赖注入](https://docs.spring.io/spring-framework/reference/core/beans/dependencies/factory-collaborators.html)。

**对象的生命周期**　默认单例 Service 会服务多个请求，不能把“本次问题”或“上次答案”存在共享字段里。局部变量适合单次调用。[ModelCalls](../../../backend/src/main/java/com/scholarvision/client/ModelCalls.java) 使用 @RequestScope，让同一请求的多个组件共享计数，请求之间互不影响。累计业务指标需要另行统计。

## 3. 文件、媒体与进程

**先校验，再落盘，再核实内容。** 前端检查主要改善体验，服务端独立检查数量、大小、扩展名、问题长度。扩展名和客户端声明的 MIME 类型无法证明内容有效。上传对象可能依赖框架管理的临时资源，需要长期保存时应在请求内完成 transferTo。大文件要考虑流式处理，getBytes 会一次取得全部内容。

[FileStorageService](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java) 使用 JDK NIO 的 Path 和 Files。日期便于分组，UUID 隔离不同请求，固定文件名便于按目录清理。原名用于展示，相对路径便于迁移。UUID 解决同名覆盖；同一请求重发仍会生成新的目录和报告。

| 名词 | 例子与意义 |
|---|---|
| 容器与流 | MP4 容纳视频流和音频流，H.264 与 AAC 分别是样本使用的视频和音频编码 |
| 音频参数 | 16 kHz 表示每秒每声道采样 16000 次。16 位 PCM 每个采样占 2 字节。70 秒单声道音频约 2240000 字节，另加 WAV 头 |
| ffprobe / FFmpeg / ffplay | 分别用于探测、转换和播放。项目只调用前两个。存在音轨不代表有可辨识的人声 |
| PDFBox / OCR | PDFBox 在 JVM 内提取文字层，原有排版和阅读顺序可能变化。扫描图片通常需要 OCR。复制表格时要核对数字与行列的对应关系 |

**进程与线程**　操作系统给不同进程提供独立地址空间。同一进程里的线程共享堆等资源，各有执行栈。Java 用 ProcessBuilder.start 启动外部进程，得到 Process 句柄。调用 PDFBox 则在原 JVM 中执行。多个请求可以由不同工作线程处理，但每个请求内部仍按顺序等待。并发表示任务在同一时间段推进，是否在同一时刻并行执行还取决于资源和调度。

**为什么要同时读输出？** 子进程输出管道容量有限。如果父进程先等退出，子进程又因写满管道而等待，双方都无法前进。[AudioExtractor.run](../../../backend/src/main/java/com/scholarvision/media/AudioExtractor.java) 启动虚拟线程读取标准输出，主流程限时等待、检查退出码，必要时结束子进程。这里的虚拟线程只负责读管道。当前丢弃标准错误会减少排障信息，实际部署可按需保留限长、去敏的错误摘要。参阅 [Java 21 Process](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/Process.html)。

**超时与取消**　ffprobe、FFmpeg 分别等待 10 和 30 秒。PDFBox 每页完成后核对 15 秒预算，单页耗时可能超出。浏览器等待 300 秒。客户端超时或关页不保证后端停止，也不能据此判断数据库是否已经提交。重试前应先查历史。

## 4. 模型、提示词与证据

ASR 把声音变成文字。LLM 根据输入生成回答。Prompt 是提供给模型的任务说明和上下文。[本版模板](../../../backend/src/main/java/com/scholarvision/service/ReportPrompt.java)依次包含任务要求、转写、论文全文和问题。当前直接放入全文，省去检索步骤，代价是输入会随材料增长。Java 字符串长度、文件字节数和模型 token 数不能直接互换。

**如何选测试替身？** 固定输出常称为 Stub，Mock 常用于检验预期交互，Spy 可以观察实际调用。项目名为 Mock 的两个客户端提供预设行为与计数，测试还使用 Spy 核实传入的具体参数。验证“调用了一次”与验证“传入了新版论文”需要不同断言。

- 音轨 PCM 摘要匹配时返回固定演讲稿。摘要只能识别已知内容，无法判断演讲含义。重新编码可能导致匹配失败。
- 模拟 LLM 返回输入长度。84 和 82 字符数相同，因此回执可以相同。应对比实际 Prompt，并确认没有把预期答案写进模板。
- “松林实验”仅在画面出现。本版不取关键帧，不能从现有语音和论文声称看到画面文字。

**如何解释实验数字？** 相对提升为 (84−80)/80 = 5%。如果两种方法使用同一个总题量 N，命中率差为 4/N，折算成 400/N 个百分点。N 为 100 时是 4 个百分点，N 为 200 时是 2 个百分点。题数不能推导人数。遇到演讲 84、论文 82，应分别标明来源并指出冲突。这些是人工预期，尚未验证真实模型。

## 5. MySQL、事务与历史查询

[reports 表](../../../database/schema.sql)使用 InnoDB、utf8mb4、BIGINT 自增主键，原件留在磁盘，路径和文字存入表中。一次分析关联一套材料，单表容易查询；复用同一论文多次会重复存储。多对多关系或文件复用成为需求后再考虑拆表。

- **CRUD** 对应增查改删。本版只使用 insert、selectList、selectById。JDBC 提供 Java 访问数据库的标准接口，MyBatis 负责映射，MyBatis-Plus 简化常见操作。下划线转驼峰让 paper_name 对应 paperName。
- **列表与详情** 列表只查六个摘要字段，按 created_at 和 id 倒序。第二排序键可以稳定同秒记录的顺序，表中有相同次序的联合索引。是否实际用索引需结合 EXPLAIN 和数据量判断。大量报告出现后应考虑分页。
- **持久化** 插入成功后自增 ID 回填。详情从数据库读出原回答，不重跑推理。历史 Prompt 通过当前模板重建，模板变化后可能与原提交不同。如需严格复现，应考虑存模板版本、模型参数或原始输入快照。
- **事务与补偿** 不在整段媒体处理和模型等待期间持有数据库事务。数据库回滚无法撤销磁盘写入或外部调用。处理失败清理本次目录；若连接中断导致提交结果未知，保留原件并核对记录。严格的一致性需求还要设计对账与恢复流程。
- **缓存陷阱** 同一 MyBatis 会话内重复查询可能命中本地缓存。此前测试先读空表，再用 JDBC 写入，第二次查询仍得空列表。已拆分测试场景。排查时还要核对数据源、事务边界和可见性。参阅 [MyBatis 本地缓存](https://mybatis.org/mybatis-3/java-api.html#Local_Cache)。

## 6. 从业务问题选择后续技术

下表是选型思路，均不表示本版已落地。先量化现象，再决定是否引入额外服务。

| 具体问题 | 常见做法 | 新增的成本或验证项 |
|---|---|---|
| 大文件断网后从头重传 | 分片上传、记录已收分片、断点续传 | 乱序、重复片、合并回执、过期清理 |
| 多实例无法共享本地磁盘 | 用 MinIO 等对象存储，数据库保存对象标识 | 网络失败、对象生命周期和数据一致性 |
| 长请求占用工作线程 | 任务 ID、持久化状态、后台线程池或 RocketMQ、前端轮询 | 接收成功与执行成功分离，需处理超时、重投和恢复 |
| 用户连续提交、消息重复投递 | 幂等键、数据库唯一约束，必要时配合 Redis 或 Redisson 协调 | 明确重复判定范围，锁不能代替结果记录 |
| 热点查询与并发压力 | Redis 缓存、限流、限制并发 | 失效策略、过期数据、过载反馈 |
| 全文超出上下文 | RAG 将材料分块后检索相关片段，可用 Qdrant 做向量检索，关键词补充专有名词，RRF 按排名融合结果 | 记录页码和时间戳，评估召回和证据质量 |
| 画面、演讲和论文证据不一致 | 关键帧、OCR、语音时间戳、跨模态对齐 | 避免把画面文字当作口述，保留各自出处 |
| 多步分析需动态选择工具 | Agent 进行规划、执行、校验；LangChain4j 可用于 Java 侧模型与工具集成 | 终止条件、成本上限、断点恢复、工具失败。固定流程仍可优先使用普通 Service |
