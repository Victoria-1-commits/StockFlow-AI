# 库存与 Agent 数据设计

```mermaid
erDiagram
    product ||--|| inventory : tracks
    product ||--o{ order_item : purchased
    orders ||--|{ order_item : contains
    orders ||--o{ order_status_history : transitions
    product ||--o{ inventory_log : changes
    orders o|--o{ abnormal_order : triggers
    sys_user ||--o{ agent_session : owns
    agent_session ||--o{ agent_execution : runs
    agent_session ||--o{ agent_message : contains
    agent_execution ||--o{ agent_tool_call : records
    agent_execution ||--o{ agent_action_proposal : proposes
    orders ||--o{ agent_action_proposal : targets
```

- V1 是初始 schema，V2 加入预占字段、状态历史和运营表，V3 补记预占变动流水。
- 已有数据库从版本 1 基线迁移。V2 用仍处于待支付或已支付的订单明细回填预占，保留既有可用库存。旧状态历史只回填当前状态和可用的初始时间。
- `inventory.version` 随写入递增，出入库的最终保护来自带数量条件的 SQL。商品表唯一 `sku` 当前是一个商品行一个规格。
- `orders(user_id,request_key)` 持久化请求幂等，`orders(status,updated_at,id)` 支持超时与延迟扫描。
- 异常指纹按类型和订单或商品去重。`order_status_history(order_id,id)` 支持按订单倒序读取。
- Agent 会话按 owner 查询，执行绑定会话，工具调用按执行 ID 和流水 ID 排序。提案按执行、订单、动作去重，并按状态、失效时间查找。
