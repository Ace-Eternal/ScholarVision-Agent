# V1.0 Step 2 · 同步分析并发基线

2026-12-21 · Codex · 本页保留换机前的 V0.5a 原始基线。换机后用相同材料与并发设置补跑了[本机 MinIO 同步对照](minio-sync.tsv)，与异步结果并列在 [Step 8](step8.md)。

V0.5a（3fbfbc1）使用[同一组输入](step1.md)，LLM 延迟 5000 ms。每轮按 1、4、16 的顺序发起三组请求。每组使用同一账号及同一对已上传资料，每个 POST 独立创建报告。Node.js 直连后端，计时不含注册、上传和页面渲染。

## 首次测量

耗时单位为毫秒，区间为组内最小值至最大值。最后一列统计约第 2 秒采样时处于模型调用中的请求线程数。

| 轮次 | 并发 | 发起至收到完整响应 | 发起至确认详情可读 | 线程数 |
| --- | ---: | ---: | ---: | ---: |
| 1 | 1 | 5147 | 5156 | 1 |
| 1 | 4 | 5194～5214 | 5204～5221 | 4 |
| 1 | 16 | 5392～5503 | 5400～5507 | 16 |
| 2 | 1 | 5119 | 5130 | 1 |
| 2 | 4 | 5190～5206 | 5199～5212 | 4 |
| 2 | 16 | 5216～5417 | 5224～5422 | 16 |
| 3 | 1 | 5111 | 5120 | 1 |
| 3 | 4 | 5177～5192 | 5184～5196 | 4 |
| 3 | 16 | 5250～5410 | 5258～5414 | 16 |

[63 条请求记录](requests.tsv)中，创建均返回 201，详情均返回 200，报告编号互异。每次 ASR、LLM 各调用一次，模拟回答一致。

- `sample` 依次包含实验时间戳、轮次、并发数和组内序号。通过 X-Sample 请求头关联 Undertow 访问记录。
- `start`、`end`、`read` 是客户端记录的 Unix 毫秒时间，依次对应发起 POST、读完响应正文、随后首次 GET 详情并解析成功。可见性检查包含额外一次往返，数据库提交时刻未单独测量。
- `httpMs` 和 `readMs` 分别为后两个时间减去 start。`thread` 为工作线程名，`inModel` 表示采样时该线程是否正在调用 MockLlmClient.generate。

## 换机复现

准备 JDK 21（含 jcmd）、Node.js 24、FFmpeg 和 ffprobe。按 [V0.5 说明](../v0.5/step6.md) 配置数据库凭据、独立 Redis 与私有 MinIO，预建实验库 sv10step2 和私有实验桶。首次测量使用本机 Redis 19579、MinIO 19408 和 V0.5a 实验桶 sv05aimport。换机按本机配置填写桶名、端点和凭据。

从仓库根目录进入 backend，使用独立终端启动服务。以下命令适用于本机 Redis 端口和已配置 MinIO 的环境。

```sh
cd backend
./mvnw package -DskipTests
export SERVER_PORT=19711 SV_MOCK_DELAY_MS=5000
export SPRING_DATASOURCE_URL='jdbc:mysql://127.0.0.1:3306/sv10step2?connectionTimeZone=LOCAL'
export SCHOLARVISION_AUTH_PREFIX=sv10step2 SPRING_DATA_REDIS_PORT=19579
export SCHOLARVISION_BACKEND=minio SV_STORAGE="$PWD/../.local/v10/step2-data"
java -jar target/scholarvision-backend-0.1.0.jar \
  --server.undertow.accesslog.enabled=true \
  --server.undertow.accesslog.rotate=false \
  --server.undertow.accesslog.dir="$PWD/../.local/v10/access" \
  '--server.undertow.accesslog.pattern=%{i,X-Sample} %I %s %U'
```

另开终端，在根目录以同一系统用户执行[测量脚本](../../../backend/src/test/sync-analysis.mjs)。可将命令中的进程查询替换成启动日志中的后端 PID。

```sh
node backend/src/test/sync-analysis.mjs "$(lsof -tiTCP:19711 -sTCP:LISTEN)"
```

每次运行创建独立测试账号、两份资料和 63 份报告。脚本打印输出目录 `.local/v10/<实验时间戳>/`，保存每组 JSON、JDK 线程快照和 requests.tsv。首次测量使用 Thread.print，仓库脚本使用 JDK 21 的 JSON 线程快照，复测九组均通过。

## 留给学习者

从提交到看到报告，时间主要花在哪里？并发数从 1 增加到 16 时，单个请求的耗时和工作线程数分别发生了什么变化？
