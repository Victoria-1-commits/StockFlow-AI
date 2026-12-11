# API 调用示例

以下路径以 `/api` 为前缀。注册和登录直接调用，其余接口在 Swagger 使用 Authorize 输入 JWT，或发送 `Authorization: Bearer <token>`。所有响应包含 `code`、`message`、`data` 和 `timestamp`。HTTP 401 表示认证失败，403 表示权限或归属校验失败，409 表示业务冲突。列表的 `page` 从 1 开始，`size` 范围 1 至 100，`items` 为当前页结果。

### 注册与登录

`POST /auth/register`

```json
{"username":"demo_buyer","password":"ReplaceWithDemoPassword","contact":{"email":"demo@example.test","phone":"13812345678"}}
```

`POST /auth/login`

```json
{"username":"demo_buyer","password":"ReplaceWithDemoPassword"}
```

| 方法及路径 | 参数与用途 |
|---|---|
| GET /me | 本人资料 |
| PUT /me | 请求体 `{"email":"new@example.test","phone":"13812345678"}` |
| GET /admin/users/{id} | 管理员查询脱敏资料 |
| PUT /admin/users/{id}/enabled | 查询参数 `enabled=false` |
| PUT /admin/users/{id}/role | 查询参数 `role=AUDITOR` |

### 商品与库存

`POST /products` 可创建商品，`PUT /products/{id}` 接收同一结构。

```json
{"sku":"CUP-001","name":"演示杯","description":"虚构商品","price":23.50}
```

| 方法及路径 | 参数与用途 |
|---|---|
| GET /products | 可选 `name=杯&page=1&size=20` |
| GET /products/{id} | 普通用户可见上架商品 |
| PUT /products/{id}/status | 查询参数 `status=ACTIVE` 或 `INACTIVE` |
| GET /products/{id}/stock | 当前可用库存 |
| POST /products/{id}/adjustments | 请求体 `{"delta":20}`，允许负数扣减 |
| GET /products/{id}/adjustments | 管理员分页查询库存流水 |

### 订单与审计

`POST /orders` 需要请求头 `Idempotency-Key: cart-checkout-001`。请将商品 ID 替换为实际已上架且有库存的商品。

```json
{"items":[{"productId":1,"quantity":1}],"recipient":"张三","address":"虚构路 5 号","phone":"13812345678"}
```

| 方法及路径 | 参数与用途 |
|---|---|
| GET /orders | 分页查询本人订单 |
| GET /orders/{id} | 订单 UUID，查询订单及明细 |
| POST /orders/{id}/demo-payment | 开发环境模拟支付 |
| POST /orders/{id}/cancel | 取消待支付或已模拟支付订单 |
| POST /admin/orders/{id}/ship | 管理员对已支付订单发货 |
| POST /orders/{id}/complete | 买家确认收货 |
| GET /admin/orders | 管理员分页查询全量订单 |
| GET /admin/orders/{id} | 管理员查询，非本人时脱敏 |
| GET /audit | 审计员查询，示例 `?actor=3&action=READ_ORDER&from=2026-01-01T00:00:00Z&page=1` |

订单明细中的 `unitPrice` 和 `productName` 是下单快照，`total` 为服务端计算总价。列表简要数据中的 `items` 为空，请调用详情接口读取明细。
