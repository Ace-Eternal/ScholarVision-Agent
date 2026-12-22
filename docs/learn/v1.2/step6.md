# V1.2 Step 6 · 接入 RocketMQ

## 启动隔离环境

从仓库根目录执行。需要 Docker Compose、JDK 21、Maven、FFmpeg、ffprobe，沿用 V1.1 的隔离 MySQL、Redis 和私有 MinIO。使用独立数据库、会话前缀和桶。模型使用仓库自带的本地模拟客户端。

```sh
export SCHOLARVISION_MQ_TOPIC=analysis-dev-126
export SCHOLARVISION_MQ_GROUP=analysis-dev-126-worker
sh dev/rocketmq/ready.sh "$SCHOLARVISION_MQ_TOPIC"
docker compose -f dev/rocketmq/compose.yaml ps
```

[启动脚本](../../../dev/rocketmq/ready.sh) 启动 NameServer 和 Broker，等待集群注册，创建 Topic 并核实路由。看到 `analysis-dev-126 -> 127.0.0.1:19911` 后再启动应用。端口 19876 和 19911 仅供本机访问，后端运行在宿主机。Broker 使用同步刷盘和独立数据卷，单节点不提供高可用保障。

在同一终端设置以下环境变量。MySQL 账号、密码及 MinIO 凭据通过本机配置提供。数据库和桶需要提前创建。

```sh
export SV_DATABASE=sv126dev
export SPRING_DATA_REDIS_PORT=19579
export SCHOLARVISION_AUTH_PREFIX=sv126dev
export SV_STORAGE="$PWD/.local/v126/work"
export SCHOLARVISION_BACKEND=minio
export SCHOLARVISION_MINIO_ENDPOINT=http://127.0.0.1:19408
export SCHOLARVISION_MINIO_BUCKET=sv126dev
cd backend
mvn -DskipTests package
java -jar target/scholarvision-backend-0.1.0.jar --server.port=19716 --scholarvision.mq.consume=false
```

## 暂停和恢复消费

关闭消费时，提交和查询接口仍然可用。使用同一组配置，保持其他同组消费者离线。提交资料库任务后记录 taskId，查询应为 QUEUED。使用 Ctrl+C 正常关闭这次启动的后端，再从 backend 目录执行以下命令。

```sh
java -jar target/scholarvision-backend-0.1.0.jar --server.port=19716 --scholarvision.mq.consume=true
```

开关在启动时生效，切换时需要重启应用，期间 HTTP 接口短暂不可用。保留原数据库、Topic 和消费者组。新组从最早可用消息开始消费，已建立进度的组沿用原进度。默认 Topic 为 analysis-task，组为 analysis-worker。切换隔离数据库时同时更换 Topic 与消费者组，避免旧消息进入新环境。

使用 Ctrl+C 停止本次后端。从仓库根目录执行以下命令，保留 Broker 数据卷。

```sh
docker compose -f dev/rocketmq/compose.yaml exec -T broker sh mqshutdown broker
docker compose -f dev/rocketmq/compose.yaml ps -a
# 等待 broker 退出后停止 NameServer
docker compose -f dev/rocketmq/compose.yaml exec -T namesrv sh mqshutdown namesrv
docker compose -f dev/rocketmq/compose.yaml ps -a
```

官方镜像中 mqshutdown 向 Java 进程发送 SIGTERM。本机验证两个容器均显示 Exited (143)，数据卷保留。

## 测试

测试使用独立 Topic、消费者组和随机数据库。在仓库根目录设置好测试专用的数据库凭据、Redis 端口、MinIO 端点、桶和凭据后执行。

```sh
topic="analysis-test-$(date +%s)"
sh dev/rocketmq/ready.sh "$topic"
cd backend
mvn -Dsv.test.topic="$topic" -Dsv.test.backend=minio test
```

任务接口测试通过真实 Broker 收发消息。并发领取和无效消息测试直接调用消费方法，使用数据库记录和模型调用次数检查结果。其余 Spring 测试关闭消费者，避免竞争测试消息。

## 实现边界

- [AnalysisTaskService](../../../backend/src/main/java/com/scholarvision/service/AnalysisTaskService.java) 先登记任务，再同步投递。只有 SEND_OK 返回 202。序列化失败时更新为 REJECTED。发送调用异常或确认结果不确定时返回 503，保留任务状态。
- [AnalysisQueue](../../../backend/src/main/java/com/scholarvision/service/AnalysisQueue.java) 每次处理一条消息，两个消费线程等待分析结束。消费失败返回 RECONSUME_LATER，日志按任务编号和消息编号关联发送与处理结果。
- [AnalysisMessage](../../../backend/src/main/java/com/scholarvision/service/AnalysisMessage.java) 只携带编号和目标。核对任务后，SUCCEEDED 直接确认。QUEUED 通过条件更新领取，竞争失败后重新查询。RUNNING、FAILED 和 REJECTED 不会重新执行。
- 本版保留登记与发送之间的空窗。没有自动补发、租约接管或死信恢复。

## 2026-12-22 实测

JDK 21、RocketMQ 5.3.2、隔离 MySQL 数据库、Redis 19579、MinIO 19408，桶 sv126test。使用仓库样本 report.mp4 和 paper-v1.pdf。ASR 与 LLM 使用本地模拟客户端或测试替身。

1. 使用校验过 SHA-512 的 Apache 发行包在 ARM64 容器内启动 NameServer 和 Broker。执行 `mvn -B -o -Dsv.test.backend=minio -Dsv.test.topic=analysis-test-126 -Dtest=AnalysisTaskApiTest test`，10 项任务接口测试通过。换用独立 Topic，执行 `mvn -B -o -Dsv.test.backend=minio -Dsv.test.topic=analysis-full-126 test`，后端全量 49 项通过，包含上述 10 项。日志位于本机 `.local/v126/api` 和 `.local/v126/full`。
2. 使用交付的官方镜像配置执行 `sh dev/rocketmq/ready.sh`，验证默认 Topic analysis-task 路由。执行 `mvn -B -o -DskipTests package` 打包，按上文命令使用端口 19716、组 analysis-task-worker 关闭消费并提交任务，重启时开启消费。任务 1 从 QUEUED 变为 SUCCEEDED，报告 1 可读取。发送与消费日志的消息编号均为 `FD001234FFFF000000000000000000101A8116B98E566F2763FB0000`。本机记录位于 `.local/v126/official2`、`.local/v126/official-smoke`、`.local/v126/app-false.log` 和 `.local/v126/app-true.log`。
3. 单条实验验证了消费者离线时的受理和恢复。20 条任务的积压对照、停止 Broker 后提交、真实 ACK 丢失、提交结果未知和死信耗尽未实测。重复消息通过消费方法测试，未采集 SQL 跟踪。未调用付费模型。
