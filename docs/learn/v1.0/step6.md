# V1.0 Step 6 · 单实例异步分析

2026-12-21 · Codex · 基线 29611fe。仅资料库网页切换到异步接口。直接上传和同步基线接口保留。使用 [V6 迁移](../../../backend/src/main/resources/db/migration/V6__analysis_tasks.sql)，首次启动自动建表。

## 契约

提交 POST /api/analysis-tasks，JSON 含 videoId、paperId（十进制字符串）及 question（去除首尾空白后 1～500 字符）。登录身份与资料归属由后端确认。先提交登记事务，再投递任务编号。两个工作线程、三个等待位，AbortPolicy 拒绝时写 REJECTED 并返回 503 ANALYSIS_BUSY。正常返回 202 和字符串 taskId，不保证最终成功。

GET /api/analysis-tasks/{taskId} 按当前用户查询，越权返回 404。QUEUED → RUNNING → SUCCEEDED 或 FAILED。成功同时提交报告与 reportId，失败保存 errorMessage。资料库每次查询结束后等两秒再查，成功时读取报告，失败或离开页面停止。刷新后不自动恢复轮询。进程崩溃会丢失内存中的工作，详见 [Step 8](step8.md)。

## MinIO 复测环境

本机已恢复 Node 24、MinIO 19408、Redis 19579 和 Undertow 19711。[启动命令与配置](minio.md) 和 [Step 8 复测数据](step8.md) 对应这套环境。下方保留首次使用 local 的操作记录，两套环境分别使用独立数据库和 Redis 前缀。

## 首次运行（local）

Windows、JDK 21、Node 22.22、MySQL 8.0.43、Redis 5、FFmpeg。根目录执行，MySQL 凭据沿用本机 .local/application.properties。先在隔离实例创建新的空库，本次库名为 sv10async1221。复跑请替换为新名称，Redis 使用独立端口和前缀。以下整理了实际命令，Redis 二进制和 Playwright 位于本机忽略目录。

```powershell
New-Item -ItemType Directory -Force .local/v10async
Start-Process .local/v02a/redis-server-5.0.14.1-windows-amd64.exe -WorkingDirectory .local/v10async -ArgumentList '--bind 127.0.0.1 --port 19779' -WindowStyle Hidden
mysql -uroot -p -e "CREATE DATABASE sv10async1221 CHARACTER SET utf8mb4"
$env:SV_DATABASE='sv10async1221'
$env:SCHOLARVISION_AUTH_PREFIX='sv10async1221'
$env:SPRING_DATA_REDIS_PORT='19779'
$env:SERVER_PORT='19721'
$env:SV_STORAGE="$PWD/.local/v10async/data"
$env:SCHOLARVISION_BACKEND='local'
$env:SV_MOCK_DELAY_MS='5000'
$base=(Resolve-Path .local/v10async).Path
Push-Location backend
mvn "-Dmaven.test.skip=true" package
Pop-Location
Copy-Item backend/target/*0.1.0.jar .local/v10async/app.jar
$app=Start-Process java -WorkingDirectory backend -ArgumentList "-jar $base/app.jar" -WindowStyle Hidden -PassThru
```

等 19721 启动后从根目录执行 [复测](step8.md)。网页开发服务器可在 frontend 设置 SV_API_PORT=19721 后运行 npm.cmd run dev。

## 本地测试

独立终端执行。测试使用独立测试库，勿指向业务库。

```powershell
$env:SPRING_DATA_REDIS_PORT='19779'
$env:SV_STORAGE="$PWD/.local/sv10-mvn-storage"
Push-Location backend
mvn -o test
Pop-Location
npm.cmd install --prefix .local/sv10browser --no-audit --no-fund playwright
$env:NODE_PATH=(Resolve-Path .local/sv10browser/node_modules).Path
$env:CHROMIUM_PATH='C:/Program Files/Google/Chrome/Application/chrome.exe'
Push-Location frontend
npm.cmd install --no-audit --no-fund --no-save
npm.cmd run build
node --test analysis-tasks.test.cjs
Pop-Location
```

后端 41 项全部通过，包括 [4 项任务测试](../../../backend/src/test/java/com/scholarvision/AnalysisTaskApiTest.java)。前端构建和模拟接口浏览器测试通过。另执行本机 node .local/sv10browser/smoke.cjs，真实前后端联调结果见 Step 8。首次离线构建缺 Redisson，在线打包补齐缓存后离线测试通过。未调用付费服务，未使用 CI。
