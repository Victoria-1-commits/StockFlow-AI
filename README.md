# StockFlow AI

StockFlow AI 是一个 Java 17 订单履约与智能运营项目。它处理并发下单、库存预占、客户端重试、超时占库和异常排查，并把需要改变业务状态的 Agent 建议交给人工审批。

**技术栈**：Spring Boot、Spring Security、MyBatis、MySQL、Redis、Flyway、Spring AI、Docker Compose。

## 核心实现与验证

| 方向 | 实现 | 验证 |
|---|---|---|
| 库存并发 | MySQL 条件更新同时改可用与预占库存 | 初始 10 件，100、500、1000 请求各成功 10 笔，库存归零 |
| 数据一致性 | Spring 事务、订单行锁、库存流水 | 跨 SKU 预占回滚、支付与取消竞争、重复释放断言 |
| 接口幂等 | 用户级请求键、摘要、数据库唯一索引 | 24 次重复下单只生成 1 笔订单，同键异参拒绝 |
| 缓存与限流 | Cache Aside、空值缓存、TTL、提交后失效、Redis Lua | 实际缓存更新及单元测试 |
| 异常与 Agent | 后端规则扫描、Spring AI Tool Calling、会话与工具证据 | 本地 MOCK 全链路，兼容模型协议测试 |
| 安全 | JWT、角色与订单归属校验、脱敏、人工审批与审计 | 越权、未审批、过期与状态变化场景 |

```mermaid
flowchart LR
    UI[运营页面] --> API[Spring Boot API]
    API --> DB[(MySQL)]
    API --> Redis[(Redis)]
    API --> Agent[查询工具与待审批提案]
    Agent --> Approval[人工审批]
    Approval --> API
    Agent -. REAL .-> Model[兼容模型服务]
```

[架构](docs/ARCHITECTURE.md) · [数据库 ER 图](docs/DATABASE_DESIGN.md) · [订单状态图](docs/BUSINESS_FLOW.md) · [并发与幂等](docs/CONCURRENCY_DESIGN.md) · [Agent 审批](docs/AGENT_DESIGN.md) · [安全设计](docs/SECURITY.md)

## 本地启动

1. 复制 `.env.example` 为 `.env`，填写独立数据库口令与 Base64 格式的 32 字节随机 JWT 密钥。使用 `python -c "import secrets,base64; print(base64.b64encode(secrets.token_bytes(32)).decode())"` 生成密钥。
2. 执行 `docker compose up -d --build --wait`，使用 `docker compose ps` 检查三项服务。应用默认绑定 `127.0.0.1:8080`，端口可由 `STOCKFLOW_PORT` 指定。
3. 打开 [运营后台](http://127.0.0.1:8080/)、[健康检查](http://127.0.0.1:8080/actuator/health) 或 [Swagger UI](http://127.0.0.1:8080/swagger-ui/index.html)。Swagger 需启用 `DOCS_ENABLED=true`。演示脚本要求 `DEMO_PAYMENT=true`。
4. 在专用开发库，设置 `STOCKFLOW_DEMO_PASSWORD` 后执行 `python scripts/verify_ai.py --url http://127.0.0.1:8080 --seed-only`。脚本会生成虚构账号和异常订单。

IDEA 本地运行前先配置 JDK 17、MySQL、Redis 和环境变量，再运行 `io.stockflow.StockFlow`。详细步骤与变量请见 [部署说明](docs/DEPLOYMENT.md) 和 [API 文档](docs/API.md)。

## 测试范围

`mvn verify` 运行 JUnit 5 构建测试，GitHub Actions 使用 Temurin 17。独立 MySQL / Redis 容器中的 HTTP 验收通过脚本执行。复现命令、原始结果、历史文档和统计口径见 [正式测试报告](docs/test-report.md)。

库存竞争 QPS 含库存不足等预期响应，1000 是请求总量，客户端工作线程上限为 150。REAL 模式需自备兼容模型和 API Key，当前未完成第三方在线验收。默认 MOCK 使用真实业务数据库，模拟模型决策。项目为单体、同步工作台，模拟支付与发货不连接真实供应商。缓存采用提交后尽力删除与 TTL 兜底。

源代码按 [MIT](LICENSE) 发布。第三方依赖适用各自许可证。

## 运行截图

以下截图来自独立 MySQL / Redis 测试库，使用虚构业务数据。

| SKU 库存与预占 | Agent 工具调用和待审批提案 | 人工审批后的执行结果 |
|---|---|---|
| ![库存管理](docs/images/inventory.png) | ![Agent 工作台](docs/images/agent.png) | ![审批中心](docs/images/approval.png) |
