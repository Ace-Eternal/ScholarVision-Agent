# V0.5a Step 6 · 同步导入运行说明

沿用 [V0.5 启动依赖](../v0.5/step6.md) 与 Flyway V5。另需 yt-dlp 和 curl，本机实测 yt-dlp 2026.10.26、curl 8.7.1。使用支持传输中大小限制的 curl 8.4 或更高版本。配置独立的 MySQL 库、私有 MinIO 桶和 Redis 前缀，本次三者均为 `sv05aimport`，Redis 端口 19579。

| 环境变量 | 用途 |
| --- | --- |
| SCHOLARVISION_IMPORT_ORIGIN | 单个受信任来源，填写协议、主机和可选端口，不带尾部斜杠。未设置时关闭导入。HTTPS 或明确配置的本机 HTTP 127.0.0.1 |
| SCHOLARVISION_IMPORT_SECONDS | 下载进程等待秒数，默认 60，隔离实验为 12 |
| SCHOLARVISION_IMPORT_EXECUTABLE | 下载器路径，默认 yt-dlp。仅用于缺失工具测试的第二个实例指向不存在的路径 |

在后端终端配置 `SCHOLARVISION_IMPORT_ORIGIN=http://127.0.0.1:19608`。进入 backend 执行 `./mvnw package -DskipTests`，分别以 SERVER_PORT 19601、19603 和独立 SV_STORAGE 目录运行 `java -jar target/scholarvision-backend-0.1.0.jar`。两实例配置相同的鉴权前缀。前端在 frontend 执行 `npm run build` 和 `SV_API_PORT=19601 npm run dev -- --port 19602 --strictPort`。

## 隔离测试

在项目根目录执行下列命令。样本依次为带音轨 MP4、静音 MP4 和超过 50 MiB 的 MP4，前两个均小于 5 分钟。样本位于本机 Git 忽略目录。脚本会启动本机 HTTP 源，注册实验账号并验证两个后端实例。19608 端口需要空闲。

```sh
node backend/src/test/import.mjs .local/v05a/source.mp4 .local/v04/s8/26214400.mp4 .local/v04/eleven.mp4
node backend/src/test/resume.mjs 19601 19603 .local/v04/s8/26214400.mp4
```

若要手动操作，给第一条命令加上 `--serve`，只启动样本源。打开本机 19602 端口，登录后在资料库视频页提交 `http://127.0.0.1:19608/source.mp4`。使用 `slow.mp4`、`partial.mp4`、`silent.mp4` 分别复现延迟、中断和无音轨场景。

下载器启动参数使用列表。请求私有目录中的 source.json 含原始链接，进程退出后随目录清理。下载器输出丢弃，curl 运行期间其进程参数可能包含完整链接。实验只使用本地样本，未验证外部站点。只配置管理员信任且有权下载的文件源。
