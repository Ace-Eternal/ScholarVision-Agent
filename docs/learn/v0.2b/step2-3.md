# V0.2b · Step 2–3 历史页基线与源码定位

2026-12-20 · Codex · V0.2a 4c53610 · MySQL 8.0.43 · [路线图](../../../ScholarVision-Roadmap.md#sv-0-2b)

## Step 2 · 同一份资料可以出现几次？

[本机预览](http://127.0.0.1:18134/) → 登录 → 历史报告。甲的前两份文件都叫 talk-1.mp4，第一份提了三个问题，第二份只问一次。乙也有这两个文件名相同、内容不同的样本。逐个核对 59 份落盘 MP4 的 SHA-256 与输入清单相符。摘要仅作为本次实验真值，业务没有这个字段。

| 账号 | 视频内容数 | 不同视频名 | 不同视频路径 | 报告行 / 接口条数 / 页面卡片 | JSON 正文字节 | 首屏中位数 | 含登录中位数 |
|---|---:|---:|---:|---|---:|---:|---:|
| b2_alice | 50 | 49 | 52 | 52 / 52 / 52 | 8082 | 24 ms | 222 ms |
| b2_bob | 5 | 4 | 7 | 7 / 7 / 7 | 1065 | 24 ms | 202 ms |

### 复现口径

1. 本机隔离库 sv_b2_20261220_2059 由空库执行 [schema.sql](../../../database/schema.sql) 建成。按 [V0.2a 启动方法](../v0.2a/run.md) 设置独立 SV_DATABASE、同名 Redis 前缀、Redis 16381、后端 18133、预览 18134、SV_STORAGE 指向仓库 .local/v02b-s2/files。启动后端附加参数 `--logging.level.com.scholarvision.mapper.ReportMapper.selectList=DEBUG`。独立复跑请换新空库、前缀与存储目录。旧个人库 scholarvision 仅查结构和条数。
2. 复用本机 .local/v02b-s2/ 中的 baseline.sql 与 files/ 可恢复小样本到另一空实验库。仅本机保留，不提交数据库、账号哈希或文件。manifest.tsv 依次为账号简称、源编号、问题序号、报告 ID、视频名、摘要。若从头制作，用 [固定样本](../../../fixtures/v0.1/README.md) 的 report.mp4，甲编号 1–50，乙 1–5。FFmpeg 复制音频，视频用 libx264 ultrafast 和滤镜 `fps=1,scale=640:360,drawbox=x=X:y=8:w=14:h=14:color=red:t=fill`，X 为甲 8n、乙 8(n+50)，以红框位置区分合成视频。上传名 talk-n.mp4，编号 2 也用 talk-1.mp4。每人 1 号分别问三次，其余各一次，问题格式如 `alice-1 研究问题 1`，搭配 paper-v1.pdf。通过现有 POST /api/reports 提交，文件处理与落库真实，ASR、LLM 为 MOCK。
3. 无头 Edge，1440×1000，每轮新浏览器上下文，每账号预热一次再登录五次。核对 GET /api/reports 返回条数、问题前缀和 DOM 卡片数。正文字节不含 HTTP 头。首屏从资源计时的历史请求发起到首个卡片按钮插入后双 requestAnimationFrame，近似可绘制时间。含登录列从登录请求发起算，不含打开首页。首卡按钮距顶部 755 px。原始 times.json 各列为账号、轮次（0 为预热）、字节、首屏毫秒、含登录毫秒、卡片数、按钮位置。
4. 首屏五次分别为甲 24、104、23、30、22 ms，乙 18、20、55、24、29 ms。小样本有波动，不能据此推断规模增长时的延迟。浏览器未测万行首屏。

### 查询计划

另建 sv_b2_plan_20261220，独立应用同一 DDL。本机 plan.sql 保存创建语句，首次仅对全新实验库运行。生成逻辑如下，仅用于隔离的空计划库，长文本留空，路径为合成值。

```sql
INSERT INTO users(username,password_hash) VALUES ('heavy','fixture'),('light','fixture');
SET SESSION cte_max_recursion_depth=10001;
INSERT INTO reports(user_id,video_name,video_path,paper_name,paper_path,audio_path,question,transcript,paper_text,answer,analysis_mode,created_at)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<10000)
SELECT IF(n%100=0,2,1),CONCAT('talk-',MOD(n,50),'.mp4'),CONCAT('fixture/',n),'paper.pdf','','',CONCAT('question-',n),'','','','MOCK',TIMESTAMPADD(SECOND,n DIV 4,'2026-12-01 00:00:00') FROM seq;
ANALYZE TABLE reports;
```

对下节日志中的 SQL 分别代入 1、2，在两库各运行 EXPLAIN 和 EXPLAIN ANALYZE。四次均为 ref，使用 idx_reports_owner_created，未见 filesort。耗时为单次执行器末行时间，不含浏览器和网络。

| 库 / 用户 | 估算行 | 实际行 | 末行 ms |
|---|---:|---:|---:|
| 59 / 甲 | 52 | 52 | 0.141 |
| 59 / 乙 | 7 | 7 | 0.0709 |
| 10000 / 大账号 | 4903 | 9900 | 9.69 |
| 10000 / 小账号 | 100 | 100 | 0.179 |

## Step 3 · 从浏览器到 SQL

1. [App.vue:47](../../../frontend/src/App.vue#L47) 挂载历史组件。[ReportHistory.vue:40–65](../../../frontend/src/components/ReportHistory.vue#L40) 在挂载或点击刷新时调用 refresh，按报告 id 循环渲染全部返回项。
2. [report.ts:12](../../../frontend/src/api/report.ts#L12) 的 listReports 发 GET /api/reports，无分页参数。[session.ts:58](../../../frontend/src/api/session.ts#L58) 添加 Bearer 凭证。
3. [SecurityConfig:63](../../../backend/src/main/java/com/scholarvision/auth/SecurityConfig.java#L63) 恢复用户身份，[ReportController:25](../../../backend/src/main/java/com/scholarvision/controller/ReportController.java#L25) 从 Principal 取用户 ID。
4. [ReportService:132](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L132) 构造 QueryWrapper，调用 [ReportMapper:8](../../../backend/src/main/java/com/scholarvision/mapper/ReportMapper.java#L8) 继承的 BaseMapper.selectList。实际 SQL 取自本机 java2.log，参数 1、2 分别返回 52、7 条。

```sql
SELECT id,video_name,paper_name,question,analysis_mode,created_at
FROM reports WHERE (user_id = ?) ORDER BY created_at DESC,id DESC;
```

[ReportListVO:6](../../../backend/src/main/java/com/scholarvision/vo/ReportListVO.java#L6) 只返回这六列。列表不取 transcript、paper_text、answer 或文件路径。详情另走 [selectOne](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L124)。联合索引按用户过滤再按时间、ID 倒序，同秒由 ID 决定先后。索引不覆盖所有返回列，SQL 没有限制返回行数。

[写入路径](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L59) 每次保存文件，[第 92 行](../../../backend/src/main/java/com/scholarvision/service/ReportService.java#L92) 插入一条报告。报告 ID 表示一次问答，文件名可能重名，路径随上传而变。

### 空库与旧库

只读检查 information_schema。旧库 scholarvision 仍有 3 条 reports，只有 reports 表、主键和 idx_reports_created。新建实验库额外有 users、可空 reports.user_id、idx_reports_owner_created 和 fk_reports_user。两边都没有独立的媒体表。[首次建表脚本第 10 行](../../../database/schema.sql#L10) 的 CREATE TABLE IF NOT EXISTS 会跳过已有 reports，不会补列、索引和外键。[已有升级脚本](../../../database/upgrade-v0.2a.sql#L10) 单独执行 ALTER TABLE。本次未升级旧库。

**关键判断**　当前读写的单位都是报告。账号过滤和排序已经生效，仍会返回该账号的全部问答记录。
