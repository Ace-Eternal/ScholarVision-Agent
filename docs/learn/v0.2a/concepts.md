# V0.2a · 从登录到读取报告

2026-12-20 · Codex · [目录](README.md) · [五道面试题](interview.md) · [方案](step5.md)

## 谁记住了谁？

像在图书馆借书一样，办证时核实身份，之后出示借阅证，馆员还要查借阅记录的归属。HTTP 请求本身不会自动证明用户是谁。后端需要把每次请求中的凭证关联到用户，再对具体资料做授权。

| 概念 | 作用 | 常见误区 |
|---|---|---|
| Cookie | 浏览器按域、路径等规则存储及随请求发送的数据 | Cookie 可携带会话 ID，也可有其他用途 |
| Session | 服务端维护的会话状态，如当前账号和到期时间 | 可保存在 JVM、Redis 等处 |
| Token | 客户端持有和出示的凭证 | 可以是不透明随机值，也可以是 JWT |
| Bearer | 用 Authorization 请求头等方式出示持有者凭证 | 谁持有有效值谁就可能使用。传输使用 HTTPS，避免写入 URL 和日志 |
| JWT | 一种声明格式。常见签名形式由 Header、Payload、Signature 三段组成 | 普通签名载荷可读，不应放密码。验证还要按应用要求检查有效期、签发者和受众 |
| Redis | 存储共享状态并按键设置过期 | 本版讨论会话与失败窗口，模型结果缓存属于另一项设计 |
| MySQL | 持久保存账号、口令摘要和资料归属 | Redis 会话过期不应删除账号或报告 |

**注册与登录的区别**：注册时用成熟库为每个口令生成独立随机盐并计算带成本参数的 PBKDF2 摘要，保存可供库校验的编码结果。盐不需要保密，能使相同密码产生不同存储结果。登录时交给库验证。密码不作令牌，令牌也不由 userId 拼出。PBKDF2 是路线图指定选型，参数需结合库版本、建议和目标机器耗时确定。

## 会话如何使用 Redis

传统 Servlet 可以通过 HttpSession 存 userId，由浏览器用 Cookie 携带 JSESSIONID。本方案改用随机 Bearer 凭证，Redis 存会话，所有后端实例查同一份状态。只有 userId 时 String 足够，需要多字段时可考虑 Hash。下列都是教学占位符。

```redis
SET sv:session:<令牌摘要> <用户ID> EX 1800 NX
GET sv:session:<令牌摘要>
TTL sv:session:<令牌摘要>
DEL sv:session:<令牌摘要>
```

- SET 配 EX 在创建时设置过期，NX 防止覆盖已有键。若未写入成功，不能把该值当作新会话返回。TTL 正数表示剩余秒数，−1 表示无过期，−2 表示不存在。
- 固定有效期：10:00 登录，有效 30 分钟，10:29 使用也在 10:30 到期。滑动有效期：10:29 有效访问后可续到 10:59。滑动策略可用 EXPIRE 并设置续期阈值和绝对上限，避免每次写入。续期不能把退出后已删除的会话重新创建。
- INCR 适合计数。单独调用 INCR 再 EXPIRE，客户端中断可能留下永不过期的计数。短 Lua 脚本可在首次递增时设定固定窗口，后续递增不重置窗口。原子执行表示期间其他命令不能插入，运行时出错不提供通用事务回滚。
- 主从复制提供副本，Sentinel 可监控和切换，Cluster 将数据分片并支持故障切换。RDB 取快照，AOF 记录写操作。恢复到旧数据可能丢失刚写入的会话或撤销，需单独评估。依赖超时、熔断和恢复探测用于限制故障影响。

## Spring、Vue 与请求生命周期

1. Vue 通过 Axios 发请求。使用 Authorization 时由应用显式附加凭证。开发环境优先使用现有 Vite 同源代理。跨域时浏览器可能先发 OPTIONS 预检，CORS 只约束浏览器跨源访问，不能替代认证和授权。
2. Servlet Filter 在 DispatcherServlet 前工作。Spring MVC HandlerInterceptor 的 preHandle 可在控制器前运行，postHandle 针对正常处理，afterCompletion 用于请求完成后的收尾。preHandle 自身拒绝的分支不能假定自己的 afterCompletion 一定执行。Spring 官方提醒 MVC 拦截器与控制器路径匹配可能不一致。
3. 身份上下文应只覆盖本次请求。ThreadLocal 按线程隔离，用 set/get/remove 操作。@RequestScope 按请求管理，项目已有 [ModelCalls](../../../backend/src/main/java/com/scholarvision/client/ModelCalls.java) 和 [ReportTimings](../../../backend/src/main/java/com/scholarvision/service/ReportTimings.java) 可供对照。线程复用、异步切线程和多进程是三个不同问题。
4. Service 在写入和查询时使用已认证的 userId。只有资料属于该用户才能返回。退出或身份变化后还要防止旧 HTTP 响应把上一位用户的报告重新画到页面上。

## 参考资料

- [OWASP 会话管理](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html) · [口令存储](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html)
- [Bearer 凭证 RFC 6750](https://www.rfc-editor.org/rfc/rfc6750) · [JWT RFC 7519](https://www.rfc-editor.org/rfc/rfc7519)
- [Redis SET](https://redis.io/docs/latest/commands/set/) · [TTL](https://redis.io/docs/latest/commands/ttl/) · [脚本执行](https://redis.io/docs/latest/develop/programmability/eval-intro/)
- [Java 21 ThreadLocal](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/ThreadLocal.html) · [Spring MVC 拦截器](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-config/interceptors.html)
