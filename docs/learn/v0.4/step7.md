# V0.4 Step 7 · 跟踪编号为 2 的分片

## 从选择文件到保存原件

以 55 MiB 视频为例，每片 5 MiB，共 11 片。编号从 0 开始，编号 2 对应第三片，字节范围为 [10485760, 15728640)。最后一片长度为 5 MiB。实际乱序实验使用 55,387,504 字节的视频。

1. [MaterialLibrary.vue](../../../frontend/src/components/MaterialLibrary.vue#L101) 按视频大小和存储能力选择上传路径。[videoUpload.ts](../../../frontend/src/api/videoUpload.ts#L13) 先分块计算整文件 SHA-256，创建任务后再次切片计算各片摘要。前端需要两遍读取。三个异步函数在同一个 JavaScript 线程上同步执行 `next++`，领取编号后才等待异步结果。
2. [VideoUploadService.create](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L73) 根据文件大小向上取整，记录任务和 24 小时有效期。合法编号满足 `0 <= index < count`。预期长度为 `min(chunk, size - (long) index * chunk)`，使用 long 避免 2 GiB 边界超出 int。
3. [part](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L150) 先检查归属、状态和声明长度，再获取 Redis 许可。请求流通过 64 KiB 缓冲区写入受控临时文件，同时核对实际长度和 SHA-256。[savePart](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java#L195) 写入私有桶的 `users/{user}/uploads/{id}/2/{uuid}`。每次请求使用独立 UUID。
4. 短事务锁定任务行，复查状态、有效期和已有分片。登记成功后客户端按回执的 size 累计已确认字节。网络异常或 429、502、503、504 最多重试两次，分别等待 500 和 1000 毫秒。三个异步函数都完成后调用完成接口。
5. [prepare](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L179) 锁定同一任务行，按整数 part_index 升序读取，检查每片长度和缺失编号。字符串排序会将 10 排在 1 和 2 之间。[乱序测试](../../../backend/src/test/uploads.mjs#L52) 倒序上传并暂缺编号 2，补齐后比较完整视频摘要，可以发现此类错误。
6. 分片齐全时提交 MERGING 状态并释放行锁。[complete](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L198) 逐个打开 MinIO 输入流，复核每片摘要，所有分片共享一个 DigestOutputStream 计算整文件 SHA-256。合并复制只使用固定大小缓冲区，磁盘仍需容纳完整视频。
7. [saveMerged](../../../backend/src/main/java/com/scholarvision/service/MaterialService.java#L161) 检查视频、生成封面并调用 [publish](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java#L227) 上传完整原件。在同一 MySQL 事务中按用户和有效内容摘要登记或复用媒体，并将上传任务改为 COMPLETED。原件发布发生在事务之前。

## 断点与并发追问

在 [VideoUploadService.java 第 207 行](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L207) 设置条件断点 `part.index() == 2`。检查 `part.key()` 和 `merge.parts().size()`。单步执行 copy 前后，预期 `Files.size(work.video())` 从 10485760 变成 15728640。该断点用于练习，未记录实际单步调试结果。

| 机制 | 在本项目中保护什么 |
| --- | --- |
| [Redis 许可](../../../backend/src/main/java/com/scholarvision/service/UploadSlots.java#L36) | 每个账号最多同时处理 3 个分片和 1 个合并请求。租期 90 秒，定时任务间隔 20 秒续期。Lua 比对持有者令牌后续期或释放。长时间停顿导致租约失效时可能短暂超限。 |
| 对象键 UUID | 两个同编号请求并发写入时，彼此无法覆盖对象内容。 |
| 任务行锁 | 分片登记和开始合并都获取同一行锁。网络传输期间状态可能变化，因此获得锁后重新读取状态和数据库时间，避免等待期间任务过期仍登记。 |
| 联合主键 | 同一任务同一编号最多登记一条有效记录。 |

**易错点：首次登记成功但响应丢失。** 重试仍会先写入新对象。相同摘要返回成功，冲突摘要返回 409，两种情况都不会采用新的对象。正常清理后原对象和原记录各保留一份，客户端在收到成功回执时累计一次。提前查询减少重复 I/O 的方案仅用于讨论。

## 清理和故障边界

- [Work.enlist](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java#L284) 注册事务回调。提交后保留被采用的对象，回滚时清理当前请求新建的对象。事务结果未知时保留候选对象并记录日志。Work.close 清理请求临时目录。
- [cleanup](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L227) 每轮结束 10 秒后再次运行。已完成、失败和过期任务每轮最多清理 500 片，先删除对象再删除分片记录。到期的 MERGING 任务需要先取得账号合并许可。到期超过一天且没有分片的终态任务才会删除。
- 合并阶段的 422 业务异常使任务进入 FAILED。其他受处理的合并异常尝试恢复 UPLOADING。已完成任务再次调用完成接口会返回冲突，尚无成功回执重放。进程在对象保存与数据库登记之间终止时，可能留下没有记录的对象或临时文件，按分片表扫描无法发现这些对象。上述进程中断场景尚未实测。
