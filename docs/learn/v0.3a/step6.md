# V0.3a · 媒体管理与开发验证

在资料库上传视频后点击“刷新资料”。视频卡片支持播放、拖动进度条、导出 MP3、取消下载、再次分析和删除。再次分析沿用已有的同步接口。静音视频可播放，语音分析和导出需要音轨。

## 数据与权限

在隔离库启动后端，Flyway 自动应用 [V4](../../../backend/src/main/resources/db/migration/V4__video_media.sql)。V4 修改视频去重索引并新增清理记录表。旧版后端的数据库结构检查会拒绝 V4 库。保留原有开发库和配套存储，使用独立的数据库、存储目录、Redis 前缀和私有桶。

本地存储和 MinIO 配置沿用 [V0.3 运行说明](../v0.3/step6.md)。两个 Spring Boot 实例共用一个 MinIO 私有桶、一个数据库和同一 Redis 前缀，各自使用独立的临时目录。

使用 JDK 21、MySQL 8、Redis、FFmpeg 和 ffprobe。确认 FFmpeg 支持 libmp3lame。按 [README](../../../README.md#首次初始化) 准备独立数据库和登录配置。在两个终端中分别从 backend 启动应用，设置以下环境变量。MinIO 端点和凭据通过本机环境提供。

| 环境变量 | 实例 A | 实例 B |
| --- | --- | --- |
| SERVER_PORT | 18351 | 18352 |
| SV_STORAGE | ../.local/v03a-a | ../.local/v03a-b |
| SV_DATABASE | scholarvision_v03a | scholarvision_v03a |
| SCHOLARVISION_AUTH_PREFIX | sv_v03a | sv_v03a |
| SCHOLARVISION_BACKEND | minio | minio |

两端都需设置 SCHOLARVISION_MINIO_ENDPOINT、SCHOLARVISION_MINIO_BUCKET、SCHOLARVISION_MINIO_ACCESS_KEY、SCHOLARVISION_MINIO_SECRET_KEY。前端从 frontend 目录启动，设置 SV_API_PORT=18351 后运行 `npm run dev`。切换至 B 时更换代理端口并重启前端。回到旧版时使用升级前配套的数据库和文件副本。

- 新视频的 JPEG 封面与原件分别存储。历史视频和封面生成失败的视频显示默认图标。
- 播放和导出凭证有效期为 10 分钟，绑定原会话和请求路径。每次访问重新检查有效资料。播放支持单个字节范围，多个范围返回 416。网络日志应隐藏 ticket 查询参数。
- MP3 在独立目录生成后通过响应流发送。页面收到完整 MP3 后交给浏览器保存。取消请求后，如果 FFmpeg 仍在转码，服务端可能直到转码结束或达到 60 秒上限才发现连接断开。
- 删除保留历史报告文本，阻止新的播放、导出和分析请求。已传输的数据仍可能留在播放器中。清理只涉及没有其他有效资料引用的原件和封面。

## 开发验证

从 backend 目录使用 JDK 21 运行 `./mvnw -o package -Dtest=DatabaseMigrationTest`。从 frontend 目录运行 `npm run build`。从仓库根目录运行下列命令，使用 Node.js 24、FFmpeg 和已启动的隔离服务。

| 命令 | 运行条件 |
| --- | --- |
| `node backend/src/test/media.mjs 18351 18352` | 两个共享 MinIO 的应用实例 |
| `node backend/src/test/media.mjs 18354 18354` | 单个本地存储应用实例 |
| `node backend/src/test/media.mjs 18351 18352 18355` | 第三个应用使用同一隔离库、Redis 和桶名，MinIO 端点指向未监听的本机端口 |

每次运行注册独立测试账号并上传仓库样本。第三种运行方式会保留故障样本。查询未清理的对象时使用以下 SQL。

```sql
SELECT video_id, object_path, status, error_message, updated_at
FROM storage_cleanup
WHERE status IN ('PENDING', 'FAILED')
ORDER BY id;
```

本轮三项迁移测试、两项本地存储测试、三项 MinIO 测试和前端构建通过。Chromium 验证上传、封面加载、播放、跳转到第 40 秒、取消和重新下载、再次分析进入论文选择、取消删除和确认删除。存储不可达时，原件与封面各留下一个 FAILED 记录，另一个实例访问旧播放地址返回 404。

尚未验证模型生成报告、多个有效资料引用同一对象、凭证自然过期、FFmpeg 超时和数据库回滚。自动补偿留待后续恢复阶段。
