# V0.5 Step 7 · 续传源码与断点

## 三处断点

1. [videoUpload.ts 第 96 行](../../../frontend/src/api/videoUpload.ts#L96)　观察 `index` 和 `uploaded`。五片任务确认前四片后，集合包含 0～3，循环跳过它们，仅发送编号 4。浏览器按页面来源、后端端口、用户 ID 和全文件 SHA-256 组合本地键。刷新后需要登录并重选文件。
2. [VideoUploadService.status 第 142 行](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L142)　观察 `part.key` 和 `part.size`。服务端按登录用户核对任务归属，取得写锁后重查状态，逐片核实 MinIO。对象缺失或长度错误时移除对应分片记录，随后校正 Redis。换账号访问原任务返回 404。浏览器没有本地编号时，[create](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L76) 按用户、大小、摘要查找未过期的活动任务。
3. [VideoUploadService.complete 第 279 行](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L279)　让两个实例同时请求完成。请求 A 持有写锁并提交视频，请求 B 等待后获取写锁。比较 B 的 `initial` 和 `current`，检查所属用户、状态、视频 ID 和视频是否已删除。若已完成且视频存在，B 直接返回已有媒体。若首次响应丢失，后续请求可在加锁前读到完成回执。

## 分片、回执与清理顺序

- [登记分片](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L231)　按任务获取读锁，校验分片长度和摘要，将临时对象写入 MinIO。MySQL 事务锁定任务行后核对状态及相同片号，登记新记录。事务提交后才把片号加入 Redis Set。
- [提交完成结果](../../../backend/src/main/java/com/scholarvision/service/MaterialService.java#L161)　按编号流式合并，核对每片及完整文件摘要。准备原件与预览后，在同一事务内登记视频、写入 `COMPLETED` 和 `video_id`。合并返回后清除进度缓存。
- [定时清理](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L319)　每轮结束后间隔 10 秒，按终态任务查询最多 500 条分片记录，先删除对象再删除明细。分片明细本身提供待清理清单。删除媒体使用的 `storage_cleanup` 表另有用途。
- [事务补偿](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java#L303)　回滚时尝试删除本次新建对象，提交时保留已登记对象。事务结果未知或清理失败会记录日志。若写完对象、登记前进程崩溃，数据库可能没有对象路径。定时任务无法发现这种孤儿对象。反向扫描 MinIO 或配置对象生命周期属于设计讨论。

## 读写锁与并发许可

[UploadProgress](../../../backend/src/main/java/com/scholarvision/service/UploadProgress.java#L41) 使用 `{鉴权前缀}:upload:{uploadId}:lock`。分片上传共享读锁，合并、放弃和核实上传中任务的进度使用写锁。同一任务的进度键以 `:info` 和 `:parts` 结尾。

[UploadSlots](../../../backend/src/main/java/com/scholarvision/service/UploadSlots.java#L44) 按账号跨实例提供三个分片许可和一个合并许可。租约为 90 秒，续约任务每轮结束后间隔 20 秒。Lua 脚本核对 UUID 后才更新有效期，避免旧持有者释放新许可。长时间停顿可能导致租约提前失效，业务线程卡死也可能持续续约。系统没有为所有账号设置统一的并发总量上限。
