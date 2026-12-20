# V0.2b · 启动、迁移与回滚

2026-12-20 · Codex · [项目启动](../../../README.md#首次初始化) · [本轮验收](step7-8.md)

## 启动选择

- **新库**　准备独立空库，在 backend 下配置 SV_DATABASE、SV_STORAGE、独立的 SCHOLARVISION_AUTH_PREFIX 和本机 Redis。按 README 启动，Flyway 自动应用 V1、V2、V3。无需手工导入 schema.sql。
- **V0.2a 副本**　旧库已有 users、reports，没有 Flyway 历史。先停写，把 SQL 快照和对应的整个存储根目录复制到新的隔离环境。核对数据库名、文件数量、账号归属和备份能否恢复。只有确认来源的副本才开启一次显式基线。
- **更早的 reports 单表库**　不能直接登记为 V1。先在副本核对旧结构，根据 [V0.2a 升级说明](../v0.2a/run.md) 使用 [增量 SQL](../../../database/upgrade-v0.2a.sql) 获得正确结构。无主记录保持不可见，不依据文件名猜测归属。
- **已有历史表**　正常启动不设置基线开关。结构、校验和或历史状态不匹配时保留日志，检查数据库和迁移文件，避免直接修历史记录。

## 升级一个已准备好的 V0.2a 隔离副本

以下为 Windows PowerShell 示例。示例库名、存储根目录和端口对应自行准备的新副本。不要使用有业务写入的库。先按根目录 README 配置本机 MySQL 连接。FFmpeg 与 ffprobe 需在 PATH 中。

```powershell
Set-Location backend
$env:SV_DATABASE='scholarvision_v02b_copy'
$env:SV_STORAGE=(Resolve-Path '../.local/v02b-copy/files').Path
$env:SCHOLARVISION_AUTH_PREFIX='sv_v02b_copy'
$env:SPRING_DATA_REDIS_PORT='16381'
$env:SERVER_PORT='18235'
$env:SV_BASELINE_V1='true'
.\mvnw.cmd spring-boot:run
```

确认启动成功后按 Ctrl+C 退出，执行以下命令复测二次启动。

```powershell
Remove-Item Env:SV_BASELINE_V1
.\mvnw.cmd spring-boot:run
```

另一个终端从项目根目录执行以下命令。

```powershell
Set-Location frontend
$env:SV_API_PORT='18235'
npm ci
npm run build
node node_modules/vite/bin/vite.js preview --host 127.0.0.1 --port 18236 --strictPort
```

浏览器访问 http://127.0.0.1:18236/ 。登录后先看资料库，切到“上传分析与历史”检查历史报告。换机前需同时迁移数据库和存储目录。仓库不包含测试库、原件快照或可用登录凭证。

### 升级后核对

```sql
SELECT DATABASE();
SELECT version, type, success FROM flyway_schema_history ORDER BY installed_rank;
SELECT user_id, COUNT(*) AS reports, COUNT(DISTINCT video_id) AS videos_used,
       COUNT(DISTINCT paper_id) AS papers_used FROM reports GROUP BY user_id;
SELECT COUNT(*) AS missing FROM reports r
LEFT JOIN videos v ON v.user_id=r.user_id AND v.id=r.video_id
LEFT JOIN papers p ON p.user_id=r.user_id AND p.id=r.paper_id
WHERE r.user_id IS NOT NULL AND (v.id IS NULL OR p.id IS NULL);
```

预期 1–3 版本成功，missing 为 0。已登记 V1 旧库的版本 1 类型为 BASELINE。分别查 videos 和 papers 才能统计独立上传、尚无报告的资料。比较报告 ID、原始内容与文件摘要，不能要求生成的 ID 连续。

### 异常处理

预检拒绝时先核对目录是否误指向 users 子层、资料是否齐全、结构是否正确。MySQL DDL 可能隐式提交，迁移中途失败不能假设已经整体回滚。保留失败副本，恢复到另一全新隔离库并复制匹配原件，修正原因后重跑。需要回到 V0.2a 时，用提交 4c53610 和升级前备份成套启动。旧库与新库不要共享会话前缀。

## 本地回归

在 backend 终端设置可用的 SPRING_DATA_REDIS_PORT，运行 `.\mvnw.cmd package` 和 `.\mvnw.cmd test "-Dtest=BenchmarkIT"`。在 frontend 运行 `npm run build`。测试需要 MySQL 建库权限，生成独立随机库。迁移测试保留沙箱库，原件来自临时测试目录。正式验收原始记录和可复用的旧版实验快照见 [Step 7–8](step7-8.md)。
