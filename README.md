# StockFlow AI

StockFlow 是一个 Java 17 订单履约与数据安全管理平台。使用 Spring Boot、Spring MVC、Spring Security、MyBatis、MySQL 8.0、Redis、JWT、Hibernate Validator 和 SpringDoc OpenAPI。应用、数据库和缓存可分别在 IDE 与容器中启动。

运营工作台新增库存预占、异常规则、Spring AI 工具调用、会话记录与人工审批。默认 MOCK 使用真实业务数据库。升级与隔离运行见 [部署文档](docs/DEPLOYMENT.md)，验收范围见 [实现状态](docs/IMPLEMENTATION_STATUS.md) 和 [AI 测试报告](docs/TEST_REPORT.md)。

## Docker Compose 启动

1. 将 `.env.example` 复制为 `.env`。填写两个不同的数据库口令和独立 JWT 签名密钥。用 `python -c "import secrets,base64; print(base64.b64encode(secrets.token_bytes(32)).decode())"` 生成 Base64 签名密钥。
2. 执行 `docker compose up -d --build`，随后通过 `docker compose ps` 查看健康状态。MySQL 初始化脚本只在空数据卷上自动执行。
3. 在启用 `DOCS_ENABLED=true` 的开发环境访问 [Swagger UI](http://localhost:8080/swagger-ui/index.html)。健康检查位于 [Actuator](http://localhost:8080/actuator/health)。
4. 注册开发账号后，使用数据库管理员执行 `db/03-promote.example.txt` 的对应语句。Compose 数据库客户端可用 `docker compose exec mysql mysql -u root -p stockflow` 打开。用注册时填写的用户名替换示例中的用户名，之后重新登录。

默认应用端口绑定本机。数据库和 Redis 仅连接容器私有网络。正常停止可用 `docker compose down`，数据卷会保留。

## Windows IDEA 与 Linux 本地运行

安装 JDK 17、Maven 3.9、MySQL 8.0、Redis，并创建 UTF-8 数据库 `stockflow`。依次执行 `db/01-schema.sql` 和可选的 `db/02-demo.sql`。在 Windows 可通过 IDEA 的 MySQL 控制台运行 SQL，或在 mysql 交互终端中用 `SOURCE db/01-schema.sql`。Linux 可用 `mysql -u root -p stockflow < db/01-schema.sql`。

在 IDEA 中导入根目录 `pom.xml`，运行 `io.stockflow.StockFlow`，或执行 `mvn spring-boot:run`。IDEA 运行配置和终端均可通过以下环境变量配置。

| 变量 | 开发环境示例或默认行为 |
|---|---|
| `DB_URL` | `jdbc:mysql://localhost:3306/stockflow?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true` |
| `DB_USER` | 默认 `stockflow` |
| `DB_PASSWORD` | 应用数据库账号的密码 |
| `JWT_SECRET` | 至少 32 个随机字节的 Base64 表示 |
| `REDIS_HOST` | 默认 `localhost` |
| `SPRING_DATA_REDIS_PORT` | 默认 `6379` |
| `DOCS_ENABLED` | 默认 `false`，开发调试可设为 `true` |
| `DEMO_PAYMENT` | 默认 `false`，开发验收时设为 `true` |

生产环境保持 Swagger 和模拟支付关闭，通过 HTTPS 对外提供 API。生产部署需要单独的数据库权限、网络与凭据配置。

## 接口与测试

- [接口调用示例](docs/API.md)
- [数据库设计与并发边界](docs/design.md)
- [测试方法与实测记录](docs/testing.md)

`mvn verify` 执行 JUnit 5 和 Mockito 测试并生成可执行 JAR。运行真实数据库验收时使用 `scripts/verify.py`。



## 下单、履约与运营

- 下单用 MySQL 条件更新预占库存。订单创建、明细和库存流水在同一事务提交。订单行锁保护支付、关单、取消和发货。
- 用户与幂等键的唯一索引配合请求摘要。同键同内容返回原单，同键不同内容返回冲突。
- Redis Cache Aside 仅用于商品详情，空值缓存与提交后删缓存结合。库存以 MySQL 为准。Redis Lua 分用户限流。
- JWT、角色权限和资源归属校验限制操作。后台查询脱敏，关键操作进入审计。Agent 查询证据并创建提案，人工审批后重新加锁检查状态。
- 默认同源运营界面，包含订单、库存、异常、Agent 和审批页。

```mermaid
flowchart LR
  UI[运营后台] --> API[Spring Boot API]
  API --> DB[(MySQL)]
  API --> Redis[(Redis)]
  API --> Agent[工具调用与提案]
  Agent --> API
  Agent -. REAL .-> Model[兼容模型服务]
```

[架构与流程](docs/ARCHITECTURE.md) · [ER 图](docs/DATABASE_DESIGN.md) · [订单状态图](docs/BUSINESS_FLOW.md) · [并发与幂等](docs/CONCURRENCY_DESIGN.md) · [Agent 审批](docs/AGENT_DESIGN.md) · [安全设计](docs/SECURITY.md) · [测试报告](docs/test-report.md)

## 测试与演示

访问应用根路径打开运营后台。要生成演示账号和异常订单，启用 MOCK 和模拟支付，在本机设置 `STOCKFLOW_DEMO_PASSWORD`，执行 `python scripts/verify_ai.py --url http://127.0.0.1:8080 --seed-only`。完整验收应使用专用数据库，省略 `--seed-only`，并通过 `--output` 指定输出路径。脚本会创建虚构数据，不应在生产库运行。

![StockFlow AI 运营概览](docs/images/overview.png)

## 局限

目前为单体、单 SKU 商品模型；模拟支付和发货不连接真实支付或承运商。外部 REAL 需自行配置 API Key。Agent 同步运行，工具预算受限。缓存失效采用事务提交后尽力删除与 TTL 兜底，存在短时不一致窗口。测试是本机正确性验收。

项目源代码按 [MIT](LICENSE) 发布。第三方依赖适用各自许可证。
