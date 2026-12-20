# V0.2a · 账号、Redis 会话与资料归属

2026-12-20 · Codex · [返回学习目录](../README.md) · [路线图](../../../ScholarVision-Roadmap.md#sv-0-2a)

Step 10 已归档。[单页复习卡](../v0.2a.md) · [Step 8 双账号对照与短会话偏差](step8.md) · [Step 9 四轮错题与答案](review.md) · [验证记录](../../../verification.md)

| 想解决的问题 | 阅读入口 |
|---|---|
| 两台电脑会共享 Cookie 吗？JWT 怎么撤销？ThreadLocal 为什么清理？登录后为什么还要判断归属？Redis 宕机怎么办？ | [五道原题及参考答案](interview.md) |
| 如何串起 Cookie、Session、Token、Redis TTL、Lua、PBKDF2 和 Spring 上下文？ | [概念与参考资料](concepts.md) |
| 采用什么接口？旧数据怎么办？如何证明甲乙互不可见？ | [Step 5 方案、迁移回滚与验收表](step5.md) |

**记住三个标识**：令牌标识当前会话，userId 标识资料所属人，reportId 定位一份报告。退出撤销会话，资料仍然属于原用户。两位用户都能登录，也不能读取彼此的报告。

[Step 6 运行、迁移与回归](run.md) · Step 7 已跳过。短会话页面计时仍待回修。下一张卡见 [V0.2b](../../../ScholarVision-Roadmap.md#sv-0-2b)。
