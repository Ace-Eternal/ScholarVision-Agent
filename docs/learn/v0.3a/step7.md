# Step 7 · 从浏览器操作追踪 Java 资源生命周期

## 播放时查看三个位置

1. [VideoActions.play](../../../frontend/src/components/VideoActions.vue#L44) 申请 stream 凭证，把地址赋给播放器并恢复位置。登录令牌留在页面内存中，播放地址也应视为敏感信息。
2. [SessionStore.mediaOwner](../../../backend/src/main/java/com/scholarvision/auth/SessionStore.java#L78) 查两次 Redis。第一次用凭证和路径定位会话，第二次读取用户 ID。请求通过认证后，[视频查询](../../../backend/src/main/java/com/scholarvision/service/MaterialService.java#L127) 再检查归属和删除状态。
3. [VideoController.stream](../../../backend/src/main/java/com/scholarvision/controller/VideoController.java#L85) 观察 start、end、length。进入 [FileStorageService.open](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java#L79)，本地通道定位到 offset，MinIO 读取使用 offset 和 length。输入流由 try-with-resources 关闭，响应输出流由 Servlet 容器管理。

**实验读法**　有声样本跳转到第 40 秒时，第二次请求从字节 262144 开始。播放器根据媒体索引定位，不能用时长比例直接换算偏移。静音样本只观察到一次 206，同样完成跳转。网络面板应一起核对请求范围、实际接收字节和 seeked 事件。

## 取消下载时观察三个时间点

| 时刻 | 实际行为 |
| --- | --- |
| [点击取消](../../../frontend/src/components/VideoActions.vue#L64) | AbortController 中止 fetch。前端成功取完整个 Blob 后才触发保存，浏览器端仍需容纳完整 MP3 |
| [等待转码](../../../backend/src/main/java/com/scholarvision/media/AudioExtractor.java#L108) | 原工作线程等待独立的 FFmpeg 进程。第 2 秒开始的 40 秒转码，即使第 5 秒点击取消，也可能到第 42 秒才结束 |
| [写入响应](../../../backend/src/main/java/com/scholarvision/controller/VideoController.java#L111) | 正常写完或写入异常都会退出资源作用域。[Work.close](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java#L258) 清理独立目录。清理失败会记录日志 |

转码期间大量取消可能同时消耗工作线程、CPU、外部进程内存和临时磁盘。若要主动终止，需要建立任务 ID 与进程的关联，校验取消者身份，并处理任务尚未启动、重复取消和跨实例定位。该机制未实现。

## 删除时检查两个独立结果

在 [MaterialService.deleteVideo](../../../backend/src/main/java/com/scholarvision/service/MaterialService.java#L232) 的路径循环处观察 user、id、video.filePath、video.coverPath。删除按钮上显示的名称不参与路径选择。

| 检查对象 | 判断依据 |
| --- | --- |
| 能否继续访问 | 复用原凭证请求新的 16 字节。先检查登录会话，再查有效资料。已删除资料返回 404 |
| 远端是否清除 | 核对 storage_cleanup 和桶中相同对象键。服务恢复后仍可存在 FAILED 记录及真实对象 |

数据库事务覆盖逻辑删除和登记清理记录。事务提交后才执行 [storage.remove](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java#L99)。如果清理结果回写之前崩溃，PENDING 只表示结果待核实。

## 会话练习中容易混淆的并发概念

| 问题 | 关键判断 |
| --- | --- |
| Range 能否限制堆内存 | 范围决定读取多少，分批复制决定传输时需要保留多少数据。开放结尾的 Range 可能覆盖完整文件 |
| 直连 MinIO 还会不会流式传输 | 可以。预签名地址负责授权，传输可分批完成。直连减轻应用带宽、工作线程和缓冲区压力，MinIO 仍负责读取 |
| 取消请求会增加一个等待线程吗 | 原有工作线程可能继续停留在 waitFor。取消网络请求不会自动终止外部进程 |
| 为什么单例成员的 Semaphore 有效 | 并发调用共享同一对象。方法内 new 会为每次调用创建独立对象。多调用一次 release 可能多出一个许可 |
| 为什么租约要配合续期 | 实例崩溃后过期机制回收许可，任务过长时续期防止提前回收。持有者校验防止过期任务释放其他任务的许可 |

## 迁移故障的断点

在 [DatabaseMigration.withMigrationLock](../../../backend/src/main/java/com/scholarvision/migration/DatabaseMigration.java#L53) 观察获取锁、进入预检和释放锁的次序。再读 [DatabaseMigrationTest](../../../backend/src/test/java/com/scholarvision/migration/DatabaseMigrationTest.java)，观察第一次迁移暂停时第二个实例的等待状态。数据库命名锁只约束使用同一锁名并连接同一 MySQL 服务的参与者。
