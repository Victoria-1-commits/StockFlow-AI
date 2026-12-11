# 学习路线

按顺序从每节的文件和方法开始，先手动跑通一次，再修改测试用例验证边界。

| 顺序 | 阅读与设计 | 常见错误和练习 |
|---|---|---|
| 1 | `StockFlow.java`、`pom.xml` 和 `application.yml`，理解启动与配置注入 | 不要把环境密码写入配置文件。练习切换开发端口 |
| 2 | `OrderController.create`、`OrderService.create`、`OrderMapper.insert` | Controller 不承担业务事务。用调试器沿请求走一遍 |
| 3 | Flyway V1–V3 与 `DATABASE_DESIGN.md` | 线上不能随意重放初始化 SQL。用 EXPLAIN 检查状态与时间索引 |
| 4 | `OrderService.transition`、`OrderLifecycleMapper.settle` | 支付无需再次减库存。逐步记录三种状态的库存变化 |
| 5 | `OrderService.create` 的 `@Transactional` | 捕获异常后返回成功会隐藏失败。构造第二个 SKU 不足的订单 |
| 6 | `OrderLifecycleMapper.reserve` | 读取再写入会竞争。用 100 个并发请求验证库存 10 |
| 7 | `OrderService.fingerprint`、`OrderMapper.byRequest` | 同键不同参数必须冲突。调换明细顺序验证语义等价 |
| 8 | `CatalogService.detail`、`RateLimit.check` | 缓存不能替代库存 SQL。对比缓存键命中和窗口触发 |
| 9 | `SecurityConfig`、`OperationsController` | 只隐藏按钮无法拦截越权。用 VIEWER Token 调审批 |
| 10 | `ModelPlanner` 构造器，识别 REAL 与 MOCK | 不提交模型密钥。先读本地协议测试 |
| 11 | `AgentTools`、`AgentExecution.Invocation.call` | 工具参数不可信。尝试缺字段或错误 UUID |
| 12 | `ModelPlanner.run` 手动回合循环 | 避免无限重试。跟踪第二次请求里包含的工具证据 |
| 13 | `Proposals.decide` 与 `OrderService.transition` | 审批时重查状态。先支付再审批旧关闭提案 |
| 14 | `Dockerfile` 与 Compose 健康检查 | 宿主机端口和容器端口有区别。用另一个端口创建隔离实例 |
| 15 | `scripts/verify.py`、`scripts/verify_ai.py` 和 `ModelPlannerTest` | 区分业务冲突和系统错误。复跑并记录测试环境 |

