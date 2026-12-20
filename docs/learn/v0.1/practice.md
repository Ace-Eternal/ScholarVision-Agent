# 工程实践与排查手册

2026-12-20 · Codex · [学习目录](../README.md) · [技术概念](concepts.md)

适用于 Windows PowerShell 和本项目的本地开发环境。新机先按[交接文档](../../../HANDOFF.md)准备代码、MySQL 和本机配置。下列命令按场景选用，不需要整页执行。

## 1. 怎样确认运行的是预期版本？

```powershell
Get-Command java,javac,mvn,node,npm,mysql,ffmpeg,ffprobe | Select-Object Name,Source
java -version
javac -version
mvn -version
node -v
mysql --version
ffmpeg -version
ffprobe -version
```

- JDK 提供编译器和运行环境。JAVA_HOME 指向 JDK 根目录，PATH 决定命令搜索顺序，IDE 还可能单独指定 SDK。曾出现 Oracle Java 入口优先于用户 PATH 的情况。要同时看 java、javac 和 Maven 报出的 JDK。保留 JDK 17 的项目可以独立选择其 SDK。
- Windows 更改环境变量后重新打开终端和 IDE。PowerShell 启动配置只影响加载该配置的会话，独立 CMD 可能不同。验证最终值比反复修改 PATH 更可靠。
- Maven 读取 pom.xml，负责依赖解析、编译、测试和打包。Wrapper 固定 Maven 版本，未全局安装 Maven 时可以在 backend 运行 `.\mvnw.cmd -v`。PowerShell 可能拆分带点的参数，例如传递 Maven 属性时把整个 `'-Dmaven=3.9.11'` 加引号。
- Node 运行前端工具。package.json 定义直接依赖和 scripts，package-lock.json 固定解析结果。新克隆优先 npm ci，按锁文件重建依赖；有意增删依赖时用 npm install 并一起检查锁文件。
- mysql --version 只说明客户端可用。服务是否监听、账号能否登录、库表是否正确要分别确认。登录后用 `SELECT VERSION(), @@port, DATABASE();` 查看实际服务。

## 2. 构建、运行与故障定位

| 工作目录 | 验证命令 | 启动命令 |
|---|---|---|
| backend | `.\mvnw.cmd package` | `.\mvnw.cmd spring-boot:run` |
| frontend | `npm ci` 后 `npm run build` | `npm run dev` |

后端使用 Java 21、Spring Boot 3.5.9、Undertow、MyBatis-Plus 和 MySQL 8。前端使用 Vue 3、TypeScript、Vite 和 Axios。实际依赖见 [pom.xml](../../../backend/pom.xml) 和 [package.json](../../../frontend/package.json)。正式部署时前端通常提供构建后的静态资源，不能假定开发代理自动存在。

**先缩小故障范围。** 同一个查询分别走后端直连和 Vite 代理。

```powershell
curl.exe -i http://127.0.0.1:8080/api/reports
curl.exe -i http://127.0.0.1:5173/api/reports
Get-NetTCPConnection -State Listen -LocalPort 5173,8080,3306
```

| 现象 | 优先检查 | 本项目里的判断依据 |
|---|---|---|
| 8080 拒绝连接 | 后端启动日志、JDK、端口占用 | 监听端口对应的 PID 是否属于本项目，确认后再决定是否重启 |
| 8080 正常、5173 失败 | 前端进程和代理目标 | Vite 开启 strictPort，5173 被占用时不会自动换端口 |
| 页面提示查询失败 | 浏览器 Network 面板看状态和响应体 | 200 加空数组表示没有报告；数据库连接失败需要修复配置 |
| MySQL 报 Access denied | 主机、端口、用户名、密码及导入文件位置 | 从 backend 启动才会按预期读取 ../.local/application.properties |
| 上传报 413 | 文件和整个请求的限制 | 视频 50 MiB、论文 10 MiB、总请求 64 MiB，multipart 本身也有开销 |
| 422 VIDEO_NO_AUDIO | 用 ffprobe 查看流 | 音频流不存在，调用次数应为 0/0 |
| 422 MOCK_AUDIO_UNKNOWN | 对照样本与音轨 | 核对 [样本卡](../../../fixtures/v0.1/README.md) 和 FFmpeg 版本；文件名相同不保证 PCM 相同 |
| 422 PDF_TEXT_EMPTY | 尝试在 PDF 中选择文字 | 本版没有 OCR，图片页不保证能取出文字 |
| 读到旧答案 | 检查页面是否清除旧状态、请求是否成功、当前 ID 和数据库 | 失败不能借用上一份报告；模板重建与原始回答要分开核对 |

运行时配置见 [application.yml](../../../backend/src/main/resources/application.yml)。通用做法是代码中保留可共享的默认参数，连接凭据随环境提供。调试日志优先记录请求标识、阶段、耗时、大小和错误码，不记录完整材料或密码。提交前同时检查配置文件内容和忽略规则。

## 3. 如何设计一组有说服力的测试？

**单元测试** 隔离小块逻辑，例如从 Report 映射到列表对象。**集成测试** 覆盖组件协作，例如 MockMvc 调用控制器后核对真实数据库、样本和提取结果。**冒烟测试** 快速判断服务能否启动和响应。**浏览器端到端测试** 覆盖选文件、表单提交、代理、接口、展示和历史重载。不同测试回答的问题不同。

仓库中可重复运行的 Java 测试见 [测试目录](../../../backend/src/test/java/com/scholarvision/)。曾使用的本地浏览器验证脚本未纳入仓库。以下命令可直接复核关键链路。

在仓库根目录执行，**每次成功会写入一份开发库报告并保留文件**。

```powershell
curl.exe -i -F "video=@fixtures/v0.1/report.mp4" -F "paper=@fixtures/v0.1/paper-v1.pdf" -F "question=视频与论文是否一致？" http://127.0.0.1:5173/api/reports
```

记下返回的 id，只把 paper-v1.pdf 换成 paper-v2.pdf。保持问题不变，比较 paperText、prompt 和 calls。登录 MySQL，选择开发库后查看最近两条，避免假定自增 ID 一定从 1 开始。

```sql
SELECT id, paper_name, analysis_mode, CHAR_LENGTH(paper_text) AS chars, created_at
FROM scholarvision.reports
ORDER BY created_at DESC, id DESC
LIMIT 2;
```

| 测试变化 | 预期观测 | 可排除的误判 |
|---|---|---|
| 原版换新版 | 正文均 388 字符，84 变 82，目录与 ID 不同 | 只看长度无法识别改动 |
| 同名不同内容 | 每份原件仍对应各自的路径 | 文件名相同不等于同一份数据 |
| 提交空白问题 | 400，ASR/LLM 为 0/0 | 参数失败不应调用模型 |
| 模拟 ASR 失败 | 502，1/0 | 下游不能越过失败继续执行 |
| 有效视频搭配损坏 PDF | 422，1/0 | 串行顺序决定已发生的成本 |
| 模拟 LLM 失败 | 502，1/1，没有新增成功行 | 尝试次数与成功次数有区别 |
| 重启后按 ID 查询 | 历史内容一致，模型调用为 0/0 | 区分内存状态与持久化记录 |

开发阶段结果见[验证记录](../../../verification.md)。旧机的 9 项 Maven 测试通过，不代表换机环境或真实付费模型已通过。测试库 scholarvision_test 与开发库分离，集成测试使用事务回滚和临时目录。数据库回滚不会自动清理文件，也不保证自增编号连续。

### 下一版如何测量性能

先选定同一台机器、同一份材料和固定问题。只改变一个条件，例如在启动后端的 PowerShell 中设置 `$env:SV_MOCK_DELAY_MS='200'`，再换成 1000 并重启。测试结束用 `Remove-Item Env:SV_MOCK_DELAY_MS` 恢复默认后重新启动。模拟失败开关为 SV_MOCK_FAIL_ASR 和 SV_MOCK_FAIL_LLM。

1. 分开记录浏览器收到响应的时间与服务端开始到写库结束的时间。当前同步接口两者接近，未来异步接口可能很快返回任务 ID，但报告仍未完成。
2. 分开记录单次请求的 ASR/LLM 尝试次数、成功率、数据是否正确。延迟增加 800 ms 不应让一次成功请求多调用模型。
3. 先预热，重复多次，保留样本数和原始耗时。中位数代表常见体验，P95 用于观察较慢请求，少量数据不足以稳定估计尾延迟。
4. 曾有两个并发请求各等待约 5.85 秒，说明两个请求可以重叠推进，不能由此推导最大吞吐量或生产环境性能。

## 4. Git 从工作区到 GitHub

**工作区 → git add → 暂存区 → git commit → 本地提交 → git push → 远程仓库。** 工作区文件加入暂存后又修改，后续改动需要再次暂存。提交保存的是暂存快照。工作区干净和已经推送是两个独立条件。

| 目的 | 命令 | 读输出时关注 |
|---|---|---|
| 查看仓库状态 | `git status -sb` | 当前分支、未跟踪文件、暂存与未暂存、领先或落后 |
| 查看远程 | `git remote -v` | origin 是远端别名；fetch 和 push 对应获取与发布 |
| 查看历史 | `git log --oneline --graph --decorate -10` | HEAD 是当前检出位置，main 是本地分支，origin/main 是本地记录的远端位置 |
| 检查未暂存修改 | `git diff` | 新增未跟踪文件要另外查看 |
| 预览暂存范围 | `git add --dry-run .` | 在根目录运行会覆盖整个项目范围 |
| 选择性暂存 | `git add -- docs/learn` 或 `git add -p` | 按文件或按改动块拆分独立提交 |
| 检查待提交内容 | `git diff --cached --stat`、`git diff --cached`、`git diff --cached --check` | 依次查规模、内容、空白问题。PDF/MP4 显示 Bin 时还需核对文件 |
| 取消暂存 | `git restore --staged -- 路径` | 保留工作区内容 |
| 创建本地提交 | `git commit -m "docs(V0.1): 补充媒体处理笔记"` | 约定使用 feat、fix、test、docs、refactor、chore 等类型，范围写版本 |
| 查看尚未发布的提交 | `git log --oneline origin/main..HEAD` | 需要最新远程状态时先 git fetch origin |
| 手动发布 | `git push origin main` | 本项目由用户决定何时发布，助手不自动推送 |

**常见误区与本项目踩过的坑**

- 忽略规则只影响尚未跟踪的内容。`storage/` 会连 Java 同名包一起忽略，`/storage/` 只匹配根目录。用 `git check-ignore -v .local/application.properties` 查看命中规则。提交源码、Wrapper、锁文件和固定样本，排除 target、dist、node_modules、凭据和运行时数据。
- 路径显示八进制转义时可用 `git -c core.quotepath=false status` 临时显示中文。长输出按 q 退出分页器，G 到末尾，或用 git --no-pager。pathspec 未匹配先查工作目录和文件名。
- LF 是换行，CRLF 是回车加换行，行尾 ^M 常提示 CR。EOF 多出空行与普通文件末尾保留一个换行不同。团队可以用 .gitattributes 约定文本换行和二进制规则，变更后再评估 git add --renormalize . 的差异。此前未完成该配置，勿把建议当作已生效规则。参考 [Git attributes](https://git-scm.com/docs/gitattributes)。
- 用 `git ls-files --stage backend/mvnw backend/mvnw.cmd` 核对 100755 和 100644。前者带可执行位，便于 Linux 运行。模式变更也能进入提交。
- 提交说明参与提交对象的标识。即使文件内容相同，修改说明也会产生新哈希，后续提交的父引用随之改变。项目曾将未发布的 Step 编号统一为 V0.1。共享历史改写前需要与协作者协调。
- 换机首选 GitHub。git clone 用于首次获取，已有仓库用 git fetch 查看变化、git pull --ff-only 在能快进时更新。Git bundle 适合离线转交 Git 历史，不含数据库和忽略目录。本项目的两份模拟报告可以从样本重建，只有需要保留原 ID、原件和时间时才另行导出数据库并迁移对应文件。
