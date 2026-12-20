# ScholarVision V0.1 面试复习卡

2026-12-20 · Codex 整理 · Step 9 阶段记录 · 代码基线 `c0e9d40`

已练习项目介绍、后端分层、文件上传和媒体处理。**下次从第 4 轮加试「进程与线程」继续。** 复习时先看题目口答，再展开对照。项目实操可配合[源码与断点指南](step7.md)。

## 第一轮 · 如何在一到两分钟内介绍项目？

**面试题**　ScholarVision 解决了什么问题？用到了哪些技术？用户上传视频和论文后，系统怎样返回结果？

<details>
<summary>展开复盘与参考回答</summary>

**本次回答**　讲清了科研场景和产品愿景，但将 PPT、OCR、混合检索、Agent 和多轮问答说成了已实现功能。下一次先说明自己完成的版本，再挑一个技术细节展开。

**参考回答**

> 我在准备学术报告时，经常需要来回对照演讲和论文中的实验数据。为方便核对，我做了 ScholarVision。V0.1 允许用户提交一段 MP4、一份文字型 PDF 和一个问题，并能从历史中找回处理结果。
>
> 前端用 Vue 3，后端用 Java 21 和 Spring Boot。后端给每次请求分配独立目录，通过 ProcessBuilder 启动 ffprobe 检查音轨，再用 FFmpeg 提取音频。PDFBox 负责提取论文全文。我把 ASR 和 LLM 抽象成两个接口，目前只接入本地模拟实现。ASR 按样本音轨匹配预置稿，LLM 接收演讲稿、论文全文和问题，返回模拟回执。成功后通过 MyBatis-Plus 把报告写入 MySQL。
>
> 我用两份只差一个数字的论文验证了模型实际收到的输入，也验证了服务重启后能按 ID 找回报告，且查询不会再次调用模型。真实识别和问答质量还没有验证。

**追问准备**　如果面试官问“怎么证明系统读了论文”，可以展示两次调用中 Prompt 的差异。两份论文长度相同，仅凭模拟回执中的字符数无法证明读取了哪一版。

</details>

## 第二轮 · 为什么划分 Controller、Service、Mapper？

**面试题**　结合一次分析说明三层职责。全部写进 Controller 能否实现？会带来哪些问题？

<details>
<summary>展开复盘与参考回答</summary>

**本次回答**　已经指出高耦合与维护困难。需要区分请求分发和业务入口，并补充 Mapper 的查询职责。

**参考回答**

> 功能上可以写在一个 Controller 里，但这样 HTTP 参数、媒体处理和 SQL 访问会混在一起。比如只想测试音频提取，也可能被迫准备整个请求和数据库环境。
>
> Spring MVC 的 DispatcherServlet 根据映射分发请求。ReportController 接收参数、检查文件数量并返回响应。ReportService 决定执行顺序和失败处理，例如没有音轨就停止后续调用。ReportMapper 继承 MyBatis-Plus 的 BaseMapper，通过 insert 保存报告，通过 selectList 和 selectById 查询列表与详情。这样更换模型或者复用音频提取逻辑时，改动范围更小。

**记忆点**　入口接收什么、业务按什么顺序执行、数据如何存取。Mapper 的职责包含增删改查，V0.1 实际使用新增与查询。

</details>

## 第三轮 · 视频、论文和问题如何一起上传？

**面试题**　前端怎样发送两个文件和一段文本？Spring Boot 怎样接收？同名文件如何避免覆盖？

<details>
<summary>展开复盘与参考回答</summary>

**本次回答**　记住了 multipart 和 UUID，忘记了后端接收文件的接口。按“前端对象 → HTTP 编码 → 后端请求 → 单个文件”记忆。

| 环节 | 项目中的具体做法 |
|---|---|
| 前端对象 | [ReportForm.vue](../../../frontend/src/components/ReportForm.vue) 用 FormData 收集 video、paper、question |
| HTTP 编码 | Axios 发送 POST /api/reports，由浏览器生成 multipart/form-data 的分隔边界 |
| 后端请求 | [ReportController.upload](../../../backend/src/main/java/com/scholarvision/controller/ReportController.java) 用 MultipartHttpServletRequest 接收整个请求 |
| 单个文件 | getFiles 返回 List&lt;MultipartFile&gt;，验证每类恰好一个文件后取出。getParameterValues 读取问题 |

**参考回答**

> 前端用 FormData 组织三个字段，并通过 Axios 一次提交。Controller 从 multipart 请求中取得两个 MultipartFile 和一个字符串。后端用 isEmpty、getSize 和 getOriginalFilename 检查空文件、大小和扩展名，实际内容再交给媒体工具和 PDFBox 验证。
>
> 每次请求都会创建一个日期加 UUID 的独立目录，通过 transferTo 保存为 video.mp4 和 paper.pdf，音频也放在同一目录。数据库保存原始名称和相对路径。即使两次上传的原始文件名完全相同，也不会共用一个存储位置。

**追问准备**　UUID 能隔离文件，但不能阻止重复提交生成两条报告。V0.1 尚未实现业务幂等。

</details>

## 第四轮 · Java 如何调用 FFmpeg？它和 PDFBox 有什么区别？

**面试题**　两者分别在哪个进程执行？上传没有音轨的视频时，系统在哪里终止？

<details>
<summary>展开复盘与参考回答</summary>

**本次回答**　记住了调用外部命令与使用 Maven 依赖的区别。还要记住 ProcessBuilder、Process，以及项目在提取前先检测音轨。

**参考回答**

> 我用 JDK 的 ProcessBuilder 配置可执行程序和参数，调用 start() 启动独立的操作系统进程，得到 Process 对象。Java 通过 waitFor 限制等待时间，检查退出码并验证输出文件。外部程序返回非零退出码时，Java 不会自动把它转换成业务异常。
>
> PDFBox 通过 Maven 引入，在 Spring Boot 所在的 JVM 内执行。程序用 Loader.loadPDF 打开文档，用 PDFTextStripper 提取文字，并通过 try-with-resources 关闭文档。
>
> 如果 ffprobe 检测不到音轨，后端就抛出业务异常，清理本次目录并返回 HTTP 422 和 VIDEO_NO_AUDIO。此时尚未启动 FFmpeg 提取音频，ASR 和 LLM 调用次数均为零，也不会写入成功报告。

### 补充追问 · ffprobe 是什么？

ffprobe 是 FFmpeg 工具套件中的媒体信息检测程序。它可以输出容器格式、时长、视频流和音频流等信息。检测到音轨只说明存在音频流，无法由此判断是否有人说话。

| 工具 | 执行位置 | 本项目中的职责 | 时间限制 |
|---|---|---|---|
| ffprobe | 独立进程 | 输出 JSON，供 Java 判断格式、时长与音轨 | 10 秒 |
| FFmpeg | 独立进程 | 将第一条音轨转换为 16 kHz、单声道、16 位 PCM WAV | 30 秒 |
| PDFBox | JVM 内部 | 逐页提取可复制的论文文字 | 15 秒预算，按页检查，无法强制中断单页 |

在项目根目录执行以下只读命令，寻找输出中两种 codec_type 和约 70 秒的 duration。

```powershell
ffprobe -v error -show_entries stream=codec_type,codec_name:format=duration -of json fixtures/v0.1/report.mp4
```

源码对照：[AudioExtractor](../../../backend/src/main/java/com/scholarvision/media/AudioExtractor.java) 的 extract、validate、run 与 [PdfTextExtractor](../../../backend/src/main/java/com/scholarvision/media/PdfTextExtractor.java) 的 extract。

</details>

## 第四轮加试 · 进程与线程（待回答）

> FFmpeg 是独立的进程。请解释进程和线程有什么区别，以及为什么 Spring Boot 可以同时处理多个用户的 HTTP 请求。

下次从这道题开始口答。后续轮次依次覆盖模型调用、数据库、Spring、异常处理、系统局限和综合面试。

## 面试前快速复核

- **真实完成**　文件上传与隔离存储、媒体检测、音频提取、PDF 全文提取、Prompt 拼接、请求级调用计数、MySQL 保存与重启查询。
- **本地模拟**　仅样本音轨匹配预置转写，LLM 返回输入回执。创建成功时 ASR 和 LLM 各调用一次，查询历史均为零。
- **未验证或尚未实现**　真实语音识别、语义问答、PPT、OCR、混合检索、Agent 和多轮对话。按学习安排跳过了独立 Step 8，已有测试见[验证记录](../../../verification.md)。
- **样本自测**　[样本卡](../../../fixtures/v0.1/README.md)中的 80→84 表示多命中 4 题、相对增加 5%。只有结合论文提供的总题量 100，才能算出命中率提高 4 个百分点。题量不能推出受试者人数。这些是验收预期，不能当作真实模型输出。

复习时优先打开三个文件：[ReportController.java](../../../backend/src/main/java/com/scholarvision/controller/ReportController.java) 看参数，[ReportService.java](../../../backend/src/main/java/com/scholarvision/service/ReportService.java) 看顺序与入库，[AudioExtractor.java](../../../backend/src/main/java/com/scholarvision/media/AudioExtractor.java) 看外部进程。
