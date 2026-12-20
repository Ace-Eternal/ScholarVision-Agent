# V0.2a · 启动、迁移与回归

2026-12-20 · Codex · [学习目录](README.md) · [设计及验收表](step5.md) · [项目启动说明](../../../README.md)

## 环境与入口

沿用 JDK 21、MySQL 8、FFmpeg、ffprobe、Node.js。新增本机 Redis，默认 127.0.0.1:6379，可在 backend 终端设置 `$env:SPRING_DATA_REDIS_PORT='16381'` 对接已启动的隔离实例。不同库和环境使用独立的 `scholarvision.auth.prefix`，不能让相同用户编号跨库复用同一会话。没有模型密钥依赖。

**新库**　选定空开发库后执行 [schema.sql](../../../database/schema.sql)。普通测试和性能基线需本机 MySQL 建库权限以及可用的独立 Redis，不共用开发库的报告。每次自动建库会保留库结构及实验记录。请使用专门的本地开发环境。

**旧库**　不能靠重复执行 CREATE TABLE IF NOT EXISTS 补列。仅在已备份的隔离副本操作，原开发库不会由程序自动修改。

1. 暂停旧实例对目标库的写入，检查 SELECT DATABASE() 和 SHOW CREATE TABLE reports，确认尚无 user_id。保存 MySQL 快照、对应的存储目录和旧版启动参数。
2. 先还原到独立空库，确认报告数、编号、路径与原件摘要一致。在仓库根目录进入 MySQL 客户端，选中这个副本后执行一次 `SOURCE database/upgrade-v0.2a.sql`。检查每条 DDL 的执行结果。
3. 核对旧行数与 `SELECT COUNT(*) FROM reports WHERE user_id IS NULL` 一致。旧行和旧文件不删除、不归给首个用户。新文件保存在 users/用户编号/日期/UUID，API 不返回磁盘路径。
4. 用新用户登录，确认列表为空、旧 ID 返回 404。切换失败时停止新写入，保留增量，在另一隔离位置恢复数据库与配套文件，换独立 Redis 前缀。禁止把旧版无归属过滤的查询接回多用户数据库。

### 端口被占用时

当本地已有旧版服务，可使用不同端口与已升级的隔离库。以下为 PowerShell 示例，库名、路径、前缀和 Redis 端口需对应同一环境。

```powershell
# 在 backend 目录，确保已创建并初始化指定数据库和 Redis
$env:SV_DATABASE='scholarvision_v02a'
$env:SV_STORAGE='../.local/v02a-files'
$env:SPRING_DATA_REDIS_PORT='16381'
$env:SERVER_PORT='18123'
$env:SCHOLARVISION_AUTH_PREFIX='sv_v02a'
.\mvnw.cmd spring-boot:run
```

```powershell
# 在另一个 frontend 终端，已有依赖时运行
$env:SV_API_PORT='18123'
npm.cmd run build
node node_modules/vite/bin/vite.js preview --host 127.0.0.1 --port 18124 --strictPort
```

访问 http://127.0.0.1:18124/ 。Vite 保留原请求 Host，使用同源 /api 代理。SV_API_PORT 仅用于选择本机后端端口，默认 8080。

## 登录与授权

- 注册名去首尾空白、转小写，3～32 位英文字母、数字或下划线。注册密码 12～128 个 Java 字符单位，不接受全空白，不裁剪。PBKDF2-HMAC-SHA256 使用独立盐，摘要含参数版本。数据库唯一索引处理并发重名。
- 每次登录单独签发随机令牌，Redis 保存摘要对应的用户编号。默认固定 1800 秒，不自动续期。失败窗口 600 秒内同一规范化用户名连续 5 次失败后，后续登录返回 429 和 Retry-After。可通过 scholarvision.auth.session-seconds、failure-seconds 调整时限。
- 每个页面只在内存持有令牌。刷新后重新登录，关闭页面不等于主动撤销。退出撤销当前会话，其他独立登录仍有效。跨标签只发送复核通知，不共享令牌。401 清理资料，503 暂时隐藏资料或提示重试退出。
- [认证过滤链](../../../backend/src/main/java/com/scholarvision/auth/SecurityConfig.java) 在报告处理前建立 Principal。[报告服务](../../../backend/src/main/java/com/scholarvision/service/ReportService.java) 只按已验证身份写入和查询。请求自带的 userId 不决定归属。无主、他人和不存在的详情统一返回 404。

## 验证

在 backend 执行 `.\mvnw.cmd package "-Dtest=*Test,BenchmarkIT"`，在 frontend 执行 `npm.cmd run build`。验证结果和实际测试限制见[验证记录](../../../verification.md)。测试环境只使用模拟模型，部署到公开网络及真实模型接入未在本轮验证。
