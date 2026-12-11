# 总体架构

```mermaid
flowchart LR
    UI[运营后台和 Swagger] --> SEC[Spring Security]
    SEC --> MVC[Controller]
    MVC --> ORD[订单与库存服务]
    MVC --> OPS[运营与异常服务]
    MVC --> AG[Agent 执行与审批]
    ORD --> MY[(MySQL)]
    OPS --> MY
    MVC --> REDIS[(Redis)]
    AG --> TOOLS[受控业务工具]
    TOOLS --> ORD
    TOOLS --> OPS
    AG --> MY
    AG -. REAL .-> LLM[OpenAI 兼容模型]
```

保留 MyBatis 的订单事务路径。新运营报表与 Agent 记录使用 JdbcTemplate 和参数绑定。前端由应用自身提供，可复用同源 API，无需前端工具链。Spring AI 1.1.2 提供协议与工具定义，应用负责工具执行循环。
