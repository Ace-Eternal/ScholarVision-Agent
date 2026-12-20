# V0.3 Step 6 · 原件存储与本地复跑

2026-12-20 · Codex · [设计与验收表](step5.md) · [上版基线](step1-3.md)

只处理视频和论文原件。客户端仍用资料 ID，接口不变。[存储实现](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java) 使用 io.minio:minio 8.5.17。默认 local，显式选择 minio 后，端点、桶和凭据必须配齐。应用不建桶、不修改桶策略。使用预先创建的私有桶。

## 启动本机测试存储

以下 PowerShell 从仓库根目录执行，前提是本机已有 minio 和 mc 可执行文件。仅使用新建的本地测试目录和随机测试凭据。将测试数据放在当前开发账号独享的目录，Windows 下子目录继承父目录权限。

```powershell
$run = 'sv03-' + [guid]::NewGuid().ToString('N')
$base = (New-Item -ItemType Directory ".local/$run").FullName
$env:MINIO_ROOT_USER = 'sv03test'
$env:MINIO_ROOT_PASSWORD = [guid]::NewGuid().ToString('N')
$server = Start-Process minio.exe -ArgumentList "server `"$base/data`" --address 127.0.0.1:19000 --console-address 127.0.0.1:19001" -PassThru -WindowStyle Hidden -RedirectStandardOutput "$base/minio.log" -RedirectStandardError "$base/minio.err"
$env:MC_CONFIG_DIR = "$base/mc"
$endpoint = 'http://127.0.0.1:19000'
while (!$server.HasExited -and !(Test-NetConnection 127.0.0.1 -Port 19000 -InformationLevel Quiet)) { Start-Sleep 1 }
if ($server.HasExited) { throw "检查 $base/minio.err" }
mc.exe alias set sv03 $endpoint $env:MINIO_ROOT_USER $env:MINIO_ROOT_PASSWORD
mc.exe mb "sv03/$run"
mc.exe anonymous get "sv03/$run"
```

确认匿名访问已禁用。继续在同一终端配置两个实例。MySQL、Redis、FFmpeg 和本地密码配置沿用 [V0.2b 运行说明](../v0.2b/run.md)。下面通过 JDBC 新建本轮隔离库，需要本机测试账号有建库权限。将 Redis 端口改为本机实际值。

```powershell
$env:SPRING_DATA_REDIS_PORT = '16381'
$env:SPRING_DATASOURCE_URL = "jdbc:mysql://127.0.0.1:3306/$($run.Replace('-','_'))?createDatabaseIfNotExist=true&connectionTimeZone=LOCAL"
$env:SCHOLARVISION_AUTH_PREFIX = $run
Set-Location backend
mvn -B package
if ($LASTEXITCODE) { throw '构建失败' }
$env:SCHOLARVISION_BACKEND = 'minio'
$env:SCHOLARVISION_MINIO_ENDPOINT = $endpoint
$env:SCHOLARVISION_MINIO_BUCKET = $run
$env:SCHOLARVISION_MINIO_ACCESS_KEY = $env:MINIO_ROOT_USER
$env:SCHOLARVISION_MINIO_SECRET_KEY = $env:MINIO_ROOT_PASSWORD
$jar = (Get-Item target/scholarvision-backend-0.1.0.jar).FullName
function Start-ScholarInstance($name, $port) {
    $env:SV_STORAGE = "$base/$name"
    Start-Process java -ArgumentList "-jar `"$jar`" --server.port=$port" -WindowStyle Hidden -PassThru -RedirectStandardOutput "$base/$name.log" -RedirectStandardError "$base/$name.err"
}
$a = Start-ScholarInstance A 18161
```

等 A.log 出现 Started ScholarVisionApplication，按[验收表](step5.md)注册、登录、上传样本并记录 ID。执行 `Stop-Process -Id $a.Id`，再执行 `$b = Start-ScholarInstance B 18162`。等 B 启动后用相同账号和资料 ID 复用。两端均用 MOCK。测试结束执行 `Stop-Process -Id $b.Id`。

## 读取、回退与清理

- 旧 users/ 相对路径仍从 SV_STORAGE 读取。原机升级时保留原根目录。不同实例无法直接读取对方的旧本地文件。相同账号重复上传同一内容会沿用旧引用，不会自动迁移。旧库首次回填仍需原件可读。
- 新对象引用为 minio://桶/users/账号/videos/随机标识.mp4 或 papers 下的 PDF。回退时将 SCHOLARVISION_BACKEND 设为 local 并重启，保留其余 MinIO 配置和服务以读取已写对象。旧程序无法读新引用。
- 每个任务在 SV_STORAGE/tmp 下独占一个目录。上传时边暂存边计算 SHA-256，SDK 从文件上传。复用时将对象流复制到任务目录，供 FFmpeg 和 PDFBox 按路径读取。关闭任务时释放临时文件。新报告 audio_path 写空串，旧 WAV 不变。
- 连接失败返回 503 STORAGE_UNAVAILABLE，可达但键缺失返回 500 MATERIAL_MISSING。明确回滚只清理本次新键。事务结果未知、清理失败或进程崩溃可能留下孤儿对象。先核对事务结果和 videos、papers、reports 中的全部引用，再决定是否清理。
- 仅在本轮测试库已停用且无需复跑后清理。用 `mc.exe ls --recursive "sv03/$run"` 对照本轮写入记录，逐个执行 `mc.exe rm "sv03/$run/$key"`，其中 $key 是核实过的完整对象键。确认空桶后执行 `mc.exe rb "sv03/$run"`，最后 `Stop-Process -Id $server.Id`。不清空共享桶，不删除已有资料。

## 实测范围

本机缺少 Docker、minio 和 mc，官方二进制下载地址返回 410。上面的 MinIO 启动指令和私有桶权限尚未实机验证。实际使用本地 s3rver 3.7.1、MinIO Java SDK、MySQL、Redis 16381 和两个独立 JVM。仅用于验证兼容接口。原始记录在 .local/v036/，包含本轮故障注入的隔离库不可用于正常开发。

| 本地检查 | 结果 |
| --- | --- |
| backend 下设置 SPRING_DATA_REDIS_PORT=16381 后运行 mvn -o -B package | 36 项通过，0 失败，0 跳过 |
| A 上传后停止，B 登录、查详情、复用 | 201、200、201。对象文件 2/2 与样本 SHA-256 一致。B 实际 GET 两个对象。 |
| 改名重复上传 PDF | 复用同一 ID，额外副本删除 |
| 隔离库触发器拒绝报告写入 | 500 DATABASE_ERROR，两个新键 DELETE 204，原有 2 份报告、2 份资料和 2 个对象保留 |
| 停止对象服务 | 上传和复用均 503，模型调用均为 0，报告详情 200 |
| JUnit 故障测试 | 第二份写入失败、单独上传与报告入库回滚、提交状态未知、跨账号拒绝、旧路径与双读 |

两端临时目录无残留。提交回执丢失使用事务状态模拟，未强杀数据库或应用验证崩溃窗口。未引入播放、分片、队列或跨实例锁。
