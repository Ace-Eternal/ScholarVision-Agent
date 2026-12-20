# ScholarVision · V0.1 Step 6.1

2026-12-20 · Codex

单机开发环境。Vue 3 表单可选择文件、输入问题和重置。历史列表通过 Vite 代理访问 Spring Boot 3.5.9、Undertow 和 MyBatis-Plus 3.5.12。当前只实现查询，尚未上传文件、调用模型或生成报告。

## 首次初始化

需要 JDK 21、Node 22.12+ 和运行在 127.0.0.1:3306 的 MySQL 8。当前电脑已初始化。新环境从仓库根目录执行 `mysql -h 127.0.0.1 -u root -p`，登录后执行以下命令。

```sql
CREATE DATABASE IF NOT EXISTS scholarvision CHARACTER SET utf8mb4;
CREATE DATABASE IF NOT EXISTS scholarvision_test CHARACTER SET utf8mb4;
USE scholarvision;
SOURCE database/schema.sql
USE scholarvision_test;
SOURCE database/schema.sql
```

在仓库根目录的 `.local/application.properties` 中填写 `spring.datasource.password` 属性，用户名默认 root，可用 `spring.datasource.username` 覆盖。也可使用环境变量 SPRING_DATASOURCE_USERNAME 和 SPRING_DATASOURCE_PASSWORD。该本地文件不提交。测试库专供集成测试，运行前 reports 应为空，测试写入会回滚。

## 启动

从仓库根目录打开两个 PowerShell 窗口。后端工作目录必须是 backend，以便加载本地配置。已安装 Maven 时也可以使用 mvn。

```powershell
Set-Location backend
.\mvnw.cmd spring-boot:run
```

前端首次安装或锁文件变化时执行 npm ci。

```powershell
Set-Location frontend
npm ci
npm run dev
```

访问 http://127.0.0.1:5173/ ，点击历史报告旁的“刷新”。空库显示“暂无历史报告”。接口错误会出现独立提示。通过 Ctrl+C 停止自己启动的服务。

## 本地验证

在 backend 执行 `.\mvnw.cmd package`，在 frontend 执行 `npm run build`。两个服务都运行时验证直连与代理。

```powershell
curl.exe -i http://127.0.0.1:8080/api/reports
curl.exe -i http://127.0.0.1:5173/api/reports
```

预期均为 HTTP 200 和 JSON 数组。列表按创建时间、ID 倒序，仅返回摘要。依次阅读 frontend/src/components/ReportHistory.vue、frontend/src/api/report.ts、backend/src/main/java/com/scholarvision 下的 controller、service、mapper 和 database/schema.sql。

需求来源见 ScholarVision-Roadmap.md 第 172 行和 fixtures/v0.1/README.md。
