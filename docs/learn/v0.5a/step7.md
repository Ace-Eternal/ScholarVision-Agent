# V0.5a Step 7 · 从输入链接到保存媒体

1. [MaterialLibrary.vue 的 importVideo](../../../frontend/src/components/MaterialLibrary.vue#L121) 提交 JSON，等待期间禁用按钮。[MaterialController](../../../backend/src/main/java/com/scholarvision/controller/MaterialController.java#L58) 从登录身份取得用户 ID。
2. [VideoImportService](../../../backend/src/main/java/com/scholarvision/service/VideoImportService.java#L43) 检查来源，复用同一账号的合并许可。每个请求使用独立工作目录。[下载方法](../../../backend/src/main/java/com/scholarvision/service/VideoImportService.java#L81) 用 yt-dlp 调用 curl 传输直链，禁止重定向并限制大小。丢弃标准输出和错误输出，避免输出管道写满。请求线程在 waitFor 等待，超时终止后代和主进程。
3. **断点放在 [MaterialService.saveVideo](../../../backend/src/main/java/com/scholarvision/service/MaterialService.java#L161)**。观察 upload、digest 和 work.video()。链接导入下载完整视频后计算 SHA-256，upload 为空。[原分片合并](../../../backend/src/main/java/com/scholarvision/service/VideoUploadService.java#L307) 传入真实任务编号。两条路径都执行媒体探测、封面生成、原件保存、按账号和内容登记。仅分片路径更新任务完成回执。

资源限制从下载开始生效。等待期间仍占用请求线程、并发许可、下载进程和临时目录。正常结束或抛出异常后，[Work.close](../../../backend/src/main/java/com/scholarvision/storage/FileStorageService.java#L331) 回收工作目录。外部强制终止 JVM 时清理不一定执行。
