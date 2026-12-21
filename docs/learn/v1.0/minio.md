# V1.0 · Windows 本机 MinIO 实验环境

2026-12-21 · Codex · 项目根目录 D:\ScholarVision-Agent。服务只监听本机，数据保留在 .local/minio10/data。未修改全局 PATH 或注册开机服务。

## 本机再次启动

在仓库根目录执行。已在运行的服务无需重复启动。MinIO 的启动脚本先检查 19408。Redis 仅在 19579 空闲且需要运行项目时启动。

```powershell
$base = (Resolve-Path .local/minio10).Path
& "$base/start.ps1"
Invoke-WebRequest http://127.0.0.1:19408/minio/health/live
if (!(Get-NetTCPConnection -LocalPort 19579 -State Listen -ErrorAction SilentlyContinue)) {
    Start-Process .local/v02a/redis-server-5.0.14.1-windows-amd64.exe -WorkingDirectory "$base/redis" -ArgumentList '--bind 127.0.0.1 --port 19579' -WindowStyle Hidden
}
Push-Location backend
mvn "-Dmaven.test.skip=true" package
$app = Start-Process java -ArgumentList '-jar target/scholarvision-backend-0.1.0.jar --spring.config.additional-location=file:../.local/minio10/application.properties' -WindowStyle Hidden -PassThru -RedirectStandardOutput "$base/app.log" -RedirectStandardError "$base/app.err"
Pop-Location
```

API 为 http://127.0.0.1:19408，控制台为 http://127.0.0.1:19409。MinIO 管理凭据以当前 Windows 用户的 DPAPI 加密保存在 .local/minio10/root.xml。后端使用限于私有实验桶 sv10minio 的独立访问密钥。本机 application.properties 和 gate.properties 包含密钥，均在 Git 忽略目录内，请勿复制到文档或提交。后端 MySQL 凭据沿用 .local/application.properties。

## 如何核实对象确实在桶里

查看 videos、papers 的 file_path。应为 minio://sv10minio/users/…，可与[对象核对表](minio-objects.tsv)逐条比对。两组原件均通过 mc 从桶内读回，SHA-256 与 fixtures/v0.1 中同名文件一致。匿名访问这四个对象和桶列表都返回 403。后端在 [FileStorageService.Work.read](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java#L277) 下载到临时工作区，供 FFmpeg 和 PDF 解析使用。

## 复测命令

在独立实验库和桶中执行，每次脚本新建账号。先等待同步脚本结束，再启动异步脚本，避免互相争用。配置中已启用 Undertow 访问日志，路径为 .local/v10/access。本次 JDK 21，Node 24.24.0 由 npm.cmd install --prefix .local/minio10 --no-audit --no-fund node-win-x64@24 安装。

```powershell
$node = "$base/node_modules/node-win-x64/bin/node.exe"
$env:SV_API_PORT = '19711'
& $node backend/src/test/sync-analysis.mjs $app.Id
& $node backend/src/test/async-analysis.mjs
Push-Location backend
mvn -o "-Dtest=AnalysisTaskApiTest" "-Dsv.test.backend=minio" "-Dspring.config.additional-location=file:../.local/minio10/gate.properties" test
Pop-Location
& $node backend/src/test/async-analysis.mjs stop
```

最后一条仅提交六个任务。仅在验证异常重启时，先核实专用进程 PID 和数据库状态，再强制结束该测试 JVM，使用相同参数重启。不要停止共享实例。查库 SQL 与测量口径见 [Step 8](step8.md)。重跑会产生新的编号。

## 安装来源

原二进制下载地址本次返回 HTTP 410。改用 conda-forge 的 Windows x64 包，核对 [server 元数据](https://api.anaconda.org/package/conda-forge/minio-server) 和 [client 元数据](https://api.anaconda.org/package/conda-forge/minio-client) 中的 SHA-256 后，用 Windows tar 解开 .conda 和其中的 pkg-*.tar.zst。

| 文件 | 下载包 | SHA-256 |
|---|---|---|
| .local/minio10/minio.exe | [MinIO RELEASE.2025-10-15T17-29-55Z](https://conda.anaconda.org/conda-forge/win-64/minio-server-2025.10.15.17.29.55-h57928b3_1.conda) | 690d60215af124cd8e15e247d971ee8ff92b79e482fb3081c8987b62fee833a6 |
| .local/minio10/bin/mc.exe | [mc 2025.08.13](https://conda.anaconda.org/conda-forge/win-64/minio-client-2025.08.13.08.35.41-h11686cb_0.conda) | fb01520e92c1b3643f73386dd61bc061e5abc2c1509e5fce3404f95494a75c70 |

换机时重新生成凭据，创建新私有桶、独立空库和 Redis 前缀。仅复制仓库无法带走本机的二进制、启动脚本、数据库或凭据。
