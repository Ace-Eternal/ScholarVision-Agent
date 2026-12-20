# V0.2b · Step 7 源码复盘与 Step 8 验收记录

2026-12-20 · Codex · [实验基线](step2-3.md) · [设计契约](step4-5.md) · [复习卡](../v0.2b.md)

**正式复验通过。** 补做 Step 6 后，迁移 56a5342、后端 f2fa8f9、前端 ea30dad 在本机隔离环境完成验证。本文最后保留了跳过 Step 6 时的旧版失败记录。

## Step 7 · 关键实现

1. [DatabaseMigration](../../../backend/src/main/java/com/scholarvision/migration/DatabaseMigration.java#L23) 先核验起点。[V1](../../../backend/src/main/resources/db/migration/V1__account_reports.sql) 对应旧账号库，[V2](../../../backend/src/main/resources/db/migration/V2__materials.sql) 建视频、论文、归属外键和索引。[V3](../../../backend/src/main/java/com/scholarvision/migration/V3__BackfillMaterials.java#L54) 按报告 ID 处理有主记录，同账号同类型同摘要复用第一份原件，保留原始路径和无主行。
2. [MaterialController](../../../backend/src/main/java/com/scholarvision/controller/MaterialController.java) 从 Principal 取用户。[MaterialService 第 116 行附近](../../../backend/src/main/java/com/scholarvision/service/MaterialService.java#L109) 可断点观察查询：固定 user_id 后按 ID 倒序，最多读 limit+1，映射为 items、hasMore、nextBefore。必须在取页前过滤用户，否则其他账号会占满名额。展示第 24 条的 ID 作为边界，第 25 条留给下一页。ID 按十进制字符串传给网页。
3. [MaterialLibrary.vue](../../../frontend/src/components/MaterialLibrary.vue#L35) 保存 before，加载更多时追加。刷新、换词、切换类型时重置，generation 排除迟到结果。[复用分析](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L66) 校验两份资料归属并建立独立音频目录，再同步分析。旧版上传通过 [saveReport](../../../backend/src/main/java/com/scholarvision/service/MaterialService.java#L176) 绑定资料。

实际 MyBatis 日志摘录。首屏没有 id 条件，搜索含字面量转义。

```sql
SELECT id,file_name,size_bytes,created_at FROM videos
WHERE (user_id = ? AND id < ?) ORDER BY id DESC LIMIT 25;
SELECT id,file_name,size_bytes,created_at FROM videos
WHERE (user_id = ? AND file_name LIKE ? ESCAPE '!') ORDER BY id DESC LIMIT 25;
```

## Step 8 · 正式对照

按 [运行说明](run.md) 使用 MySQL 8.0.43、Redis 16381、本地 MOCK。原始实验仅保存在本机 .local/v02b-accept/。旧版基线为 .local/v02b-s2/baseline.sql 和 files/ 的独立副本，未写入个人库。表中库名以 sv_b2a_ 开头、_2144 结尾。

| 项目 | 旧版或输入 | 本次结果 | 差异与证据 |
|---|---|---|---|
| 空库 empty | 无表 | 无开关连续启动两次，历史 1、2、3 各一次，初始报告 0 | e1.log、e2.log |
| 合法旧库 old | 59 份报告、177 个文件 | 首次显式基线，二启关闭开关。甲 52 份报告关联 50 个视频、1 篇论文，乙 7 份关联 5 个视频、1 篇论文 | o1.log、o2.log。59 份 ID、问题、转写、论文正文、回答与源数据一致。原件及两条关联路径逐条核对摘要通过 |
| 异常结构 wrong、缺文件 missing | 仅 reports；合法表结构但缺原件 | 两者均在基线前拒绝启动，分别保留 1 和 2 张业务表，无 Flyway 历史，缺件副本保留 59 条 | w1.log、f1.log。根因分别为未知结构及报告 ID 对应的原件错误，失败后的 Undertow 清理另有次生异常 |
| 浏览器翻页 | 旧接口全量报告 | 首屏后上传视频 #60。按 before=29、5 追加 24、24、2，完整集合为 52 到 4 再加 1，无重复遗漏，刷新首条为 60 | browser.json、library.png。ID 有间隙，不能按连续编号推算条数 |
| 搜索和归属 | 甲乙均有同名文件 | 第二页后搜索 TALK-1.mp4，游标清空，仅得甲的 #4、#1。乙另登录仅见 59、58、57、56、53 | browser.json。跨账号引用视频或论文分别返回 404 |
| 复用与去重 | 原件仅能随问答提交 | 页面选视频 #4、论文 #1 提问，201 新报告 #60，历史可见。甲现有 51 视频，53 报告。另在 empty 库同账号四次并发上传同一视频只生成一项，旧入口和复用入口生成两份报告，共用一个视频和一篇论文 | browser.json、数据库复核、LibraryApiTest |

### 同数据首屏

用额外 perf 副本保留上传前状态，Edge 1440×1000，新上下文，预热一次后五次。计时从列表请求开始到首张卡片插入并经过两帧。旧版为报告摘要，新版为视频卡片，字段和资源类型不同。原始记录 pre.json、post.json。

| 账号 | 旧版条数 / 正文字节 / P50 | 新版条数 / 正文字节 / P50 |
|---|---|---|
| 甲 | 52 / 8082 / 21 ms | 24 / 2204 / 21 ms |
| 乙 | 7 / 1065 / 18 ms | 5 / 490 / 23 ms |

首屏传输更少，五次小样本没有证明耗时降低。旧历史页仍会全量读取报告。

### 万行同表对照

在 scale 的真实 videos 表复制 Step 2 计划库 10000 行合成元数据，填入不同摘要，大小为常量，未提供实际万份媒体。大账号 9900 行，小账号每 100 个 ID 一行，共 100 行。ANALYZE TABLE 后只在隔离副本切换 uk_videos_owner 的 INVISIBLE / VISIBLE，最后恢复可见。使用相同 GET /api/videos 参数和实际投影，EXPLAIN ANALYZE 读取 25 条，接口展示 24 条。下列行数取底层迭代器实际输出，包含索引条件下推的影响，不等于物理读盘数。

| 条件 | 索引不可见 | 索引可见 | 正文字节，前后相同 |
|---|---|---|---:|
| 小账号首页 | 摘要索引 + 排序，100 | 摘要索引 + 排序，100 | 2183 |
| 小账号 before=5000 | 摘要索引 + 排序，49 | 用户与 ID 联合范围逆序，25 | 2182 |
| 大账号包含 talk-49.mp4 | 主键逆序，1202 | 主键逆序，1202 | 2206 |
| 大账号首页 | 主键逆序，26 | 主键逆序，26 | 2206 |

四组前后响应摘要一致。证据为 hidden-plans.txt、visible-plans.txt、hidden.json、visible.json。真实表还包含摘要唯一索引，执行计划与下文早期临时表不同。不能声称所有查询都选用分页索引。

### 回归与失败样本

后端 mvn -o -B package 共 29 项通过，单跑 BenchmarkIT 通过，前端 npm run build 通过。原始 tests3.log、benchmark.log，基线目录 .local/benchmarks/v0.2b/20261220_214853_5cd32cd3，共 26 次请求（含预热），16 成功，10 次预期模拟失败，付费调用 0。新 dbInsertMs 包括摘要计算与资料登记。

首轮打包受旧验收进程锁定 JAR 影响，改用独立副本启动并恢复旧版预览。测试断言兼容性修正后，分页测试曾因跨请求共用测试事务而命中 MyBatis 会话缓存。在夹具模拟下一次请求前清理测试会话缓存，保留原断言，另由真实浏览器复测。没有更改生产缓存策略。浏览器首轮脚本在创建页面前监听响应失败，修正监听时序后全程通过。

## 历史记录 · 补做 Step 6 前

以下仅对应旧提交 4c53610，保留最初发现的差异。当时工作区只有文档，未部署 V0.2b。

### 旧版三处源码

1. **数据库起点**　[schema.sql](../../../database/schema.sql#L10) 建 users、reports，[旧升级脚本](../../../database/upgrade-v0.2a.sql#L10) 增加归属列。未发现 V0.2b Flyway 迁移。旧表每份问答一行，资料 ID 和回填引用尚不存在。
2. **实际查询和返回值**　[ReportController](../../../backend/src/main/java/com/scholarvision/controller/ReportController.java#L25) 取 Principal 的用户 ID，[ReportService](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L149) 经 [ReportMapper](../../../backend/src/main/java/com/scholarvision/mapper/ReportMapper.java#L8) 查询，逐行转成 [ReportListVO](../../../backend/src/main/java/com/scholarvision/vo/ReportListVO.java#L6)。建议在 ReportService.java 当前第 155 行打断点，观察 userId、query 以及返回集合长度。浏览器登录甲后点历史报告刷新，预期 52 条。
3. **网页状态**　[report.ts](../../../frontend/src/api/report.ts#L12) 接收数组，[ReportHistory.vue](../../../frontend/src/components/ReportHistory.vue#L40) 整体替换列表，按报告 ID 渲染。没有 hasMore 或 nextBefore。后续按展示末项翻页，换词时清空旧列表和边界，避免沿用另一个结果集的位置。

旧版日志中的查询如下。user_id 在 SQL 内限定归属。若先取全局前 25 条再用 Java 过滤，别人的数据会挤占名额，可能把有更多资料的账号误判为已到底。

```sql
SELECT id,video_name,paper_name,question,analysis_mode,created_at
FROM reports WHERE (user_id = ?) ORDER BY created_at DESC,id DESC;
```

### 旧版应用实测

隔离库 sv_b2_20261220_2059，预览 18134，后端 18133，Edge 1440×1000，甲乙各预热一次后测五次。首屏计时方法与 [Step 2](step2-3.md) 相同。文件均相对于本机 .local/v02b-s2/，原始数据不随 Git 迁移。

| 项目 | Step 2 旧版 | 当前复测 | 差异及证据 |
|---|---|---|---|
| 甲的报告页 | 52 条，8082 B，24 ms | 52 条，8082 B，23 ms | 条数和 JSON 正文字节不变。times.json、step8-times.json，首屏 23/21/23/23/26 ms |
| 乙的报告页 | 7 条，1065 B，24 ms | 7 条，1065 B，19 ms | 同上。16/13/19/21/19 ms。两次为相同实现，不能据时间差宣称优化 |
| 分页参数 | 甲全量 52 条 | 登录甲后 GET /api/reports?limit=24&before=27 仍为 200、52 条、8082 B | 失败样本，旧接口未处理参数，不能用于资料分页 |
| 资料接口 | 无 | 同一有效会话访问 /api/videos?limit=24 和 /api/papers?limit=24 均为 403，空正文 | 无可用资料响应。结合源码未见对应路由，不能据 403 认定通过归属验证 |
| 资料 UI、搜索重置、跨账号引用 | 无 | 未测 | 回 Step 6 落实接口和 Vue，随后在真实网页重新验证 |
| 空库、合法旧库各启动两次，未知结构拒绝 | 没有 Flyway | 未测 | 回 Step 6 完成迁移再隔离复测。现库仅有 users、reports，59 条报告 |

### 旧版补充实验 · MySQL 8.0.43 临时表

以下验证设计中的 SQL，不能替代应用验收。仅在同一个连接建立 TEMPORARY TABLE，断开后自动释放。step8-sql.txt 为原始输出。

**小样本**　用 manifest.tsv 的报告 ID 和视频摘要关联 reports，按 user_id、摘要选最早报告，按最早报告 ID 递增分配临时资料 ID。甲 1–50，乙 51–55。甲首屏取 25 条，展示 50–27。插入甲 ID 56 后，以 27、3 为严格上界继续读取，依次展示 26–3、2–1。程序断言拼接后严格等于 50 到 1。重新查甲共 51 条，最大 ID 56，两个账号各有两份匹配 talk-1.mp4 的资料。未经过新版上传、回填或网页刷新。

**万行合成元数据**　从 sv_b2_plan_20261220.reports 复制 id、user_id、video_name、常量大小 1000、created_at 到临时 probe，主键 id。大账号 9900 条，小账号每隔 100 个 ID 一条，共 100 条。先只有主键，再加 UNIQUE owner_id(user_id,id)，同一批数据逐一执行以下 SQL。行数为 EXPLAIN ANALYZE 的底层扫描迭代器实际输出，不等于物理磁盘 I/O。

```sql
EXPLAIN ANALYZE
SELECT id, file_name, size_bytes, created_at
FROM probe WHERE user_id = 2
ORDER BY id DESC LIMIT 25;
```

| WHERE 条件 | 仅主键逆序 | 增加联合索引后 | 返回及证据 |
|---|---:|---:|---|
| user_id = 2 | 2401 | 25 | PRIMARY 扫描变 owner_id 等值查找 |
| user_id = 2 AND id < 5000 | 2500 | 25 | PRIMARY 范围变 owner_id 范围 |
| user_id = 1 AND file_name LIKE '%talk-49.mp4%' | 1202 | 1189 | owner_id 定位账号后仍逐行过滤文件名 |

三组均返回 25 条，前后各组的有序 ID 序列已自动比对相同。临时表没有 HTTP 响应，无法报告新版字节数。以后应固定字段和分页大小比较索引扫描量，再单独比较全量与分页的 HTTP 正文字节。禁止将旧报告响应和临时 SQL 拼成新版性能结论。
