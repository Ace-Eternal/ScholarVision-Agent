# V0.2a · Step 9 面试错题与参考答案

2026-12-20 · Codex · [单页复习卡](../v0.2a.md) · [原五题](interview.md) · [对照实验](step8.md)

本次选第二、四、五、六轮。下列题目按知识点合并。跳过题只留自测提示，未作答的题保留讲解，不计作独立掌握。

## 第二轮 · Redis 会话与 Token

**1. 为什么选随机 Token + Redis？** 多个后端实例能按同一个令牌查询会话，退出时删除当前记录即可撤销。不同电脑仍各自持有凭证。默认本机会话需要额外解决跨实例共享。纯 JWT 若仅验签和检查有效期，删除客户端副本后其他副本仍可能可用。引入撤销表会增加服务端状态。当前方案的代价是认证依赖 Redis。

**2. TTL 到期会立刻释放内存吗？** 访问时 Redis 会判断是否过期，过期键按不存在处理，后台也会主动抽样清理。内存淘汰由内存压力触发，可能删除仍有效的键。业务自行保存过期时间并允许读取旧缓存是另一种设计。

**3. LRU 能保护会话吗？** Redis 近似淘汰最久未访问的候选键。会话也有 TTL，可能被 volatile-lru 选中。可分开部署会话与缓存，独立选择内存策略。noeviction 可能拒绝新写入，仍需监控容量。

**4. 活跃用户如何续期？** 当前固定 1800 秒。若改为滑动过期，可在请求认证环节用 GETEX 读取字符串会话并重设 TTL，或在验证后用 EXPIRE 续期。普通 GET 不会刷新 TTL。

## 第四轮 · Lua 与失败窗口

**1. 为什么合并 INCR 和 EXPIRE？** 首次计数后若应用中断，未设置 TTL 的计数可能长期累积。单次 Lua 阻止其他请求插入，执行错误不会自动撤销已完成的写入。见 [SessionStore](../../../backend/src/main/java/com/scholarvision/auth/SessionStore.java)。

**2. 输错五次后锁多久？** 当前首次失败开始计时 600 秒。10:00 首错、10:09 第五错，约 10:10 解除。若要求第五错再锁满十分钟，可在第 1 和第 5 次都设置 TTL。只在第 5 次设置会让前四次无限累积。固定窗口不等同于任意连续十分钟的滑动统计。

**3. 两个脚本都原子，为什么还会超限？** 计数为 4，两请求先后通过检查，再分别验错密码，各返回 401，计数变 6。下一请求才会被拒绝。检查和更新之间存在并发窗口。

**跳过自测**　单例方法加 synchronized 能协调几个 JVM？不同用户名是否也要排队？

## 第五轮 · MySQL 与并发注册

**1. 两个请求都查不到用户名怎么办？** 在默认 RR 下，普通 SELECT 通常是快照读，事务注解不能让注册整体串行。InnoDB 唯一性检查遇到未提交的冲突记录会等待，先写者提交后另一方通常收到重复键错误，回滚则可继续尝试。项目[直接插入](../../../backend/src/main/java/com/scholarvision/auth/UserController.java#L54)，先查再插是面试假设。

**2. 用户名索引为什么有序？** 题设 id 是主键，聚簇索引叶子保存行，用户名二级索引按字符串排序规则组织，叶子携带主键。按用户名查整行，命中后通常先取 id，再回表。只取用户名和 id 通常能用覆盖索引。两次树查找不代表两次磁盘读取。

**3. 为什么偏好较短、递增的主键？** BIGINT 占 8 字节，UUID 二进制占 16 字节，常见文本有 36 个字符。长主键还会增大二级索引。随机写入分散，容易引发中间页分裂。两种键的 B+ 树都保持平衡。

**4. ACID 与隔离级别是什么？** 原子性、一致性、隔离性、持久性。读未提交可能脏读，读已提交可能不可重复读，InnoDB 可重复读通过一致性快照及加锁查询中的范围锁处理不同并发场景。串行化约束更强。隔离级别不能代替声明唯一约束。

**5. 为什么重复用户名返回 409？** 注册入口把 DuplicateKeyException 转成 USERNAME_TAKEN。[全局处理器](../../../backend/src/main/java/com/scholarvision/exception/GlobalExceptionHandler.java) 用 @RestControllerAdvice 和 @ExceptionHandler 输出统一响应。遗漏转换时会落入数据库异常分支，返回 500。

**跳过自测**　使用分布式锁后，数据库还应保留唯一约束吗？

## 第六轮 · 故障、恢复与缓存

**1. Redis 宕机后哪些功能可用？** 注册只写 MySQL，按代码仍可注册。登录先查失败窗口，认证要查会话，依赖不可用返回 503。空 Redis 恢复后原会话和失败计数都消失，旧凭证返回 401。报告保存在 MySQL。

**2. 能否跳过 Redis？** 身份无法确认时拒绝访问（Fail-Closed）。可选的论文缓存故障时可绕过缓存并限流回源（Fail-Open），仍须校验权限。

**3. RDB 与 AOF 如何恢复？** RDB 恢复最近快照，之后的写入可能丢失。AOF 记录写入，everysec 通常可能损失约一秒。恢复数据需要时间，持久化本身无法在停机期间接管请求。

**4. 谁能接替故障节点？** 复制提供副本，Sentinel 协调故障转移和主节点发现，Cluster 通过 16384 个槽分片并支持故障转移。异步复制可能丢失刚完成的会话撤销。此处是架构讨论，未部署演练。

**5. 如何区分三个缓存问题？** 不存在的 ID 反复回源是穿透，可短期缓存空值或用布隆过滤器。单个热点失效是击穿，可互斥重建并再次检查缓存。大量键同时失效或服务中断是雪崩，可打散 TTL、限流和降级。

**6. 论文标题修改后如何处理缓存？** 旁路缓存通常在数据库提交后删除缓存，下次读再加载。先删除可能让读请求重新缓存旧值。提交后删除仍有旧读迟到和删除失败的风险，可结合 TTL、可靠重试和版本校验。论文查询缓存尚未实现。

**跳过自测**　用户增长时，先测哪些指标来决定是否引入分片和异步任务？

## 核对资料

[Redis 过期](https://redis.io/docs/latest/commands/expire/) · [Lua](https://redis.io/docs/latest/develop/programmability/eval-intro/) · [持久化](https://redis.io/docs/latest/operate/oss_and_stack/management/persistence/) · [Sentinel](https://redis.io/docs/latest/operate/oss_and_stack/management/sentinel/) · [Cluster](https://redis.io/docs/latest/operate/oss_and_stack/management/cluster-tutorial/) · [InnoDB 索引](https://dev.mysql.com/doc/refman/8.4/en/innodb-index-types.html) · [事务隔离](https://dev.mysql.com/doc/refman/8.4/en/innodb-transaction-isolation-levels.html)
