# V0.2a Step 5 · 账号、会话与资料归属设计

2026-12-20 · Codex · 基线 0954456，验收记录 8035041 · [学习目录](README.md) · [路线图](../../../ScholarVision-Roadmap.md#sv-0-2a)

**推荐**　MySQL 记录用户与资料归属，Redis 保存随机 Bearer 令牌对应的会话。每次访问恢复当前身份，所有资料查询按所属人筛选。这样可以在多实例之间共享登录状态，主动退出后让旧凭证在后续请求中失效。代价是认证路径新增 Redis 访问、部署和故障处理。以下是待实现的契约，未做双浏览器实测。

## 1. 为什么需要两层判断

[数据库定义](../../../database/schema.sql) 只有 reports，没有 user_id。[ReportService](../../../backend/src/main/java/com/scholarvision/service/ReportService.java) 写报告时未绑定用户，listReports 只选择摘要列并按时间和 ID 倒序，getReport 直接 selectById。[文件保存](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java) 用日期和 UUID 避免同名覆盖，但 UUID 不能判断归属。[前端请求](../../../frontend/src/api/report.ts) 尚未传递身份。在 Vue 过滤列表挡不住直接请求详情。

| 比较项 | 单 JVM 内存会话 | Redis 会话（本版推荐） |
|---|---|---|
| 查询成本 | 本地查找，无外部网络请求 | 每次认证需要 Redis 查询 |
| 扩容 | 需会话粘滞或复制 | 多个实例共用同一记录 |
| 应用重启 | 未持久化会话丢失 | 客户端仍持有令牌且 Redis 记录有效，可继续使用 |
| 主动退出 | 本实例删除本地记录 | 删除当前会话，其他实例后续从同一主节点校验 |
| 会话存储异常 | 进程终止时服务一并中断 | 超时返回 503，停止受保护读写，恢复后重新验证 |

纯自包含 JWT 本地验证方便，但仅清除浏览器副本不能立即撤销其他副本。本版不增加 JWT、刷新令牌、单点登录或模型结果缓存。

## 2. 账号与会话的拟定规则

- **账号**　users 包含 id、username、password_hash、created_at。建议用户名去首尾空格后限定 3～32 个 ASCII 字母、数字或下划线，统一小写，数据库唯一索引兜底。密码建议 12～128 个字符，不裁剪、不改大小写。拒绝空值或超限；用成熟库生成带独立随机盐的 PBKDF2 编码，保存算法、参数、盐和摘要。参数按[口令存储建议](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html)与本机校验耗时确定。
- **会话**　登录成功由服务端用安全随机源生成 32 字节凭证并进行 Base64URL 编码。Redis 使用带环境前缀的令牌摘要作键，值为 userId。单次 SET NX EX 写入成功后才返回凭证。固定 1800 秒，不滑动续期，每次登录独立，退出只撤销本次。TTL 是本版建议值，可缩短用于测试。
- **失败窗口**　建议按规范化用户名计数。Lua 原子递增并只在首次失败时设置 600 秒过期。前 5 次错误登录返回 401，窗口内第 6 次起在校验前返回 429 和 Retry-After。未达到上限时成功登录清除该计数。账号不存在与密码错误使用相同对外响应。测试并发递增不丢数。单账号限流可能影响同账号的正常用户，后续按实际滥用风险调整。
- **身份入口**　按路线图在统一请求拦截处读取 Authorization。建议用 Spring Security 过滤器链统一保护 /api/**，只放行注册、登录与必要的合法预检。若使用 MVC 拦截器衔接用户上下文，不仅靠路径匹配判断权限，见 [Spring 的说明](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-config/interceptors.html)。身份只保留在框架请求上下文，业务层显式取得已验证用户。无身份则拒绝，不能回退到全表查询。
- **凭证边界**　登录以外的响应不回传凭证；日志、实验 JSON、异常、URL 不含密码、令牌或授权头。受保护响应设置 Cache-Control: no-store。开发环境沿用 Vite 代理，若需跨域仅允许配置的前端来源、GET/POST/OPTIONS 及实际请求头。部署使用 HTTPS。

## 3. HTTP 契约与页面行为

统一前缀 /api。账号请求用 JSON，创建报告保留 multipart/form-data。除注册和登录外，业务请求带 `Authorization: Bearer <token>`，不接收用户指定的归属。成功响应按下表，错误沿用 [GlobalExceptionHandler](../../../backend/src/main/java/com/scholarvision/exception/GlobalExceptionHandler.java) 的 code、message、calls 结构。入口拒绝时 calls.asr 与 calls.llm 都为 0，过滤器异常也要遵循此结构。

| 接口 | 输入 | 成功 | 失败与页面处理 |
|---|---|---|---|
| POST /user/register | username、password | 201，返回 id、username，转到登录 | 400 参数错误；409 USERNAME_TAKEN，保留用户名并提示更换 |
| POST /user/login | username、password | 200，返回 token、tokenType=Bearer、expiresIn=1800、user.id、user.username | 401 INVALID_CREDENTIALS 仅提示账号或密码错误；429 LOGIN_THROTTLED 显示等待时间 |
| POST /user/logout | 当前令牌，无正文 | Redis 确认删除后 204，无响应体 | 已失效返回 401，按已退出清理；撤销无法确认时 503，不能提示退出成功 |
| POST /reports | video、paper、question | 201，报告归当前用户，返回详情 | 继承已有文件与模型错误；无身份不得进入存储或模型调用 |
| GET /reports | 无 userId 参数 | 200，当前用户的摘要数组，可为空 | 仅返回本人报告，继承现有排序 |
| GET /reports/{id} | 正整数报告 ID | 200，本人详情，不再运行模型 | 他人、无主、不存在均返回 404 REPORT_NOT_FOUND，关闭详情并提示不可用 |

**状态码必须区分**　受保护请求的 401 SESSION_INVALID 表示缺失、失效或过期，清理会话并跳转登录。403 留给明确禁止的操作，不清当前身份。报告详情统一 404，避免透露其他人的记录是否存在。Redis 不可用返回 503 SESSION_UNAVAILABLE，遮蔽资料并提供重试，不执行匿名降级。注册只依赖 MySQL，登录、退出与资料操作依赖 Redis。

**前端状态**　建议令牌只放当前页面内存，刷新后重新登录，换取不把 Bearer 长期留在浏览器存储中的代价。刷新后重新登录仍可从 MySQL 取回历史。用同源 BroadcastChannel 通知其他标签重新检查当前会话，不广播令牌。退出时立即隐藏旧资料并取消待处理请求，确认 204 或 401 后销毁本地凭证，503 时保留撤销重试入口。其他独立会话验证仍有效则保留。切换账号时清空表单、列表、详情、latestReportId、提示词及文件引用，按会话代次丢弃旧请求的迟到响应。已开始的后台同步操作可能仍按原拥有者完成，不把它的结果显示给下一用户。

## 4. 资料归属与两条关键查询

数据库新增可空 reports.user_id，类型与 users.id 一致，建立外键和 (user_id, created_at, id) 索引。新写入必须有有效用户，NULL 仅保留旧资料。一次请求取得同一个 userId，供存储路径和报告写入使用。下面是参数化查询示意，Step 6 通过 MyBatis-Plus 实现。

```sql
SELECT id, video_name, paper_name, question, analysis_mode, created_at
FROM reports
WHERE user_id = :currentUserId
ORDER BY created_at DESC, id DESC;

SELECT * FROM reports
WHERE id = :reportId AND user_id = :currentUserId;
```

新文件使用独立根目录下的 users/{userId}/{日期}/{UUID}/。显示名可相同，实际文件不能互相覆盖。原文件名仅作元数据。禁止把存储根目录当静态资源暴露。当前不增加下载接口，后续按报告归属查到文件后再读取。检查 [前端详情类型](../../../frontend/src/types/report.ts) 中的路径字段与依赖，不能把路径当访问凭据。

## 5. 先迁移演练，再开放访问

1. **留档**　只使用隔离副本。记录库名、报告总数、ID、文件路径与摘要；保存 schema、数据库快照和配套文件，在另一空环境验证可恢复。避免复制真实凭证。
2. **增加结构**　现有 schema.sql 的 CREATE TABLE IF NOT EXISTS 不会给旧表补列。暂停旧写入，单独执行增量迁移，先创建 users，再增加可空归属列、索引和外键。新库初始化也要生成相同结构。MySQL DDL 可能隐式提交，每一步检查实际结构，不依赖一笔事务回滚。Flyway 属于后续版本。
3. **隔离无主资料**　已有行保留 NULL，原文件保留在未公开的旧目录。迁移前 N 条应对应 N 条 NULL。新注册账号的初始列表必须为空，即使它是第一个账号。禁止默认分配或按文件名猜归属。
4. **切换与验证**　仅启用带身份约束的新读写路径，旧实例退出流量。创建甲乙报告，核对有主数据、文件和旧行计数。失败则停止开放访问。
5. **回滚**　先停止写入并保存失败现场。未产生新业务数据时在隔离位置恢复同一时点的库与文件，核对清单。已有新数据时保留新用户、归属和文件增量，优先修复前进。不得将旧版全表查询直接接到含多用户资料的库。回退后使用独立会话命名空间并重新登录，不清空共享 Redis。

## 6. 可执行验收清单（全部待测）

使用独立 MySQL、临时 Redis、隔离存储及本地 Mock。浏览器甲乙用两个独立上下文，另开同源标签测试退出联动。固定样本见 [fixtures/v0.1](../../../fixtures/v0.1/README.md)。

| 编号 | 输入或操作 | 预期与取证 |
|---|---|---|
| A01 | 迁移含 N 条旧报告的副本，首次注册 alice | 旧行与文件不变，N 条仍无主，alice 列表为空，旧 ID 404 |
| A02 | 并发注册 bob 与 BOB | 一个 201、一个 409，库内只有一个规范化名称 |
| A03 | 缺令牌、错误令牌分别访问列表、详情、上传 | 401，调用 0/0，无新增报告和业务文件 |
| A04 | 甲乙分别上传 report.mp4、paper-v1.pdf，问题为“创新点？”和“不足？” | 各 201，两个 ID 与路径不同，各见 1 条，刷新重新登录后仍各 1 条 |
| A05 | 乙直查甲 ID、查不存在 ID、尝试提交他人 userId | 前两项同为 404 且无内容；伪造字段不得改变归属 |
| A06 | 甲退出后重放旧请求、切换标签，乙继续操作 | 甲退出 204，重放 401，旧结果不闪回，乙查询 200 |
| A07 | 有效期缩短为 3 秒，等待键过期后查报告 | 401，清理旧状态，重新登录后原报告仍在 |
| A08 | 连续 5 次错密，再尝试第 6 次；缩短窗口后复测 | 5 次 401 后 429，窗口结束可正常登录；不同账号互不影响 |
| A09 | 暂停 Redis，测试登录、列表、上传与退出，再恢复 | 503，无匿名读取、写入或假退出；恢复后有效会话可重试，撤销后旧令牌 401 |
| A10 | 重启后端并在 TTL 内重放仍有效的凭证，另用第二会话测试单端退出 | Redis 保留时仍能访问；撤销一端不影响另一端 |
| A11 | 复跑旧回归和基线，验证迁移回退 | 测试先建立独立身份，注册登录不计入报告 RT，原指标和错误结构可比；快照恢复后行数与文件摘要一致 |
| A12 | 同一缺少必要字段的表单分别匿名、已登录提交 | 匿名 401，已登录 400。列表排序测试要给插入的报告绑定测试用户，避免空结果掩盖错误 |

每项记录执行环境、请求状态、调用计数和数据库变化。严禁把真实凭证抄进实验报告。现有 [ReportApiTest](../../../backend/src/test/java/com/scholarvision/ReportApiTest.java)、[MaterialUploadTest](../../../backend/src/test/java/com/scholarvision/MaterialUploadTest.java)、[BenchmarkIT](../../../backend/src/test/java/com/scholarvision/BenchmarkIT.java) 需随 Step 6 改成带身份的夹具，另外保留匿名拒绝断言，不能为跑通旧测试而关闭认证。

**Step 6 的两个提交边界**　先账号、Redis 会话、退出与页面联动，再收紧文件归属、列表和详情并完成双账号回归。第一批在隔离环境验证，归属约束完整前不向多用户开放。当前停在设计阶段。
