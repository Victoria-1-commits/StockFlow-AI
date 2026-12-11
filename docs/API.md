# StockFlow AI API

原有 Swagger 和 `docs/LEGACY_API.md` 仍适用于原版接口。以下接口需携带 `Authorization: Bearer <token>`。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | /api/ops/dashboard | 今日和近 24 小时统计 |
| GET | /api/ops/orders?page=1&status=PAID | 订单筛选 |
| GET | /api/ops/orders/{id} | 脱敏详情与时间线 |
| POST | /api/ops/orders/{id}/close | 运营手动关闭已超时的待支付单 |
| GET | /api/ops/inventory | 库存列表 |
| GET | /api/ops/inventory/{id}/history | 库存流水 |
| GET | /api/ops/anomalies | 开放异常 |
| POST | /api/ops/scan | 立即扫描 |
| POST / GET | /api/agent/sessions | 创建 / 列出自己的会话 |
| GET | /api/agent/sessions/{id} | 打开自己的历史会话 |
| POST | /api/agent/sessions/{id}/run | 运行分析 |
| GET | /api/agent/executions/{id} | 读取自己的执行证据 |
| GET | /api/agent/proposals | 提案列表 |
| POST | /api/agent/proposals/{id}/decision | 运营人工审批 |

运行请求体示例 `{"question":"分析今天的异常订单"}`。审批请求体示例 `{"approve":true}`。


## 异常与审批分页

- `GET /api/ops/anomalies/page?page=2&kind=LOW_STOCK` 查询开放异常，省略 `kind` 时包含全部异常类型。
- `GET /api/agent/proposals/page?page=1&state=EXPIRED` 查询当前角色可见的提案，省略 `state` 时包含全部审批状态。
- 每页 10 条，返回 `page`、`items` 和 `hasNext`。原列表接口保留供已有脚本使用。
- `GET /api/ops/inventory/page?page=1&productId=40` 支持库存分页和可选的商品 ID 精确查询。
