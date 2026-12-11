# 并发、事务与缓存

```mermaid
sequenceDiagram
    participant C as 客户端
    participant A as 订单服务
    participant D as MySQL
    C->>A: 创建订单和幂等键
    A->>D: 用户行锁加查幂等
    A->>D: 逐 SKU 条件更新可用和预占
    A->>D: 写订单、明细、库存与状态流水
    D-->>A: 提交或整体回滚
    A-->>C: 订单或业务冲突
```

同用户并发创建通过用户行锁串行查幂等，相同摘要返回原单，不同摘要报冲突。SKU 按 ID 排序，预占失败时回滚所有已操作 SKU。支付、取消、发货和关闭共享订单行锁。同一笔取消只返还一次。无需 Redis 分布式锁。

商品详情用 Cache Aside，空值缓存与随机 TTL 保持原实现。数据库提交后淘汰缓存，仍可能发生并发读旧值回填，最终受 TTL 约束。库存读取和变更直接访问 MySQL。Redis Lua 原子递增及设置固定窗口 TTL，下单限流故障时继续依靠数据库保障库存，Agent 限流故障时拒绝模型执行。
