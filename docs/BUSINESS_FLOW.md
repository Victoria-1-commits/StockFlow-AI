# 订单库存闭环

```mermaid
stateDiagram-v2
    [*] --> PENDING_PAYMENT
    PENDING_PAYMENT --> PAID: 模拟支付
    PENDING_PAYMENT --> CANCELLED: 取消并释放
    PENDING_PAYMENT --> CLOSED: 超时关闭并释放
    PAID --> CANCELLED: 取消并释放
    PAID --> SHIPPED: 发货确认并结清预占
    SHIPPED --> COMPLETED: 确认收货
```

下单从可用转入预占，支付不改变两者，取消和超时关闭将预占返还可用。发货消费预占，确认收货不再变更库存。日志记录两个库存字段各自的增量与订单的状态变化。SKU 可用库存不超过 5 时视为低库存。待支付 30 分钟和已支付未发货 24 小时触发异常。
