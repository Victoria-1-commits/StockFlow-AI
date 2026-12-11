# Windows Docker Compose 部署

在项目根目录保留已有 `.env` 或复制 `.env.example` 后填写数据库口令、JWT 密钥。首次运行建议使用独立 Compose 项目，使已有 StockFlow 数据卷保持独立。

```powershell
$env:COMPOSE_PROJECT_NAME='stockflow-ai-check'
$env:STOCKFLOW_PORT='18081'
$env:AGENT_MODE='MOCK'
$env:DEMO_PAYMENT='true'
docker compose up -d --build --wait
docker compose ps
```

打开 [运营页面](http://127.0.0.1:18081/) 和 [健康检查](http://127.0.0.1:18081/actuator/health)。既有 StockFlow 使用 18080。相同 Compose 项目名称和端口用于后续启动与停用。使用 `docker compose stop` 保留数据。

## 初始化和验收

```powershell
python scripts/verify_ai.py --url http://127.0.0.1:18081 --output outputs/stockflow-ai-compose.json
```

需要可登录的演示账号时，先给当前终端设置 `STOCKFLOW_DEMO_PASSWORD`，再使用脚本的 `--seed-only` 选项。脚本会返回生成的用户名和异常订单 ID，密码取自你设置的环境变量。脚本需要 Docker Compose 的开发库权限，会保留本轮虚构数据。在线模式请设置 `AGENT_MODE=REAL`、`LLM_API_KEY`、`LLM_BASE_URL`、`LLM_MODEL` 后重建应用配置。没有密钥时以 MOCK 运行。

## IDEA 本地运行

使用 JDK 17 导入 Maven 项目。配置本机 MySQL 和 Redis，运行 `io.stockflow.StockFlow`。空数据库由 Flyway 从 V1 建表，已有旧库升级前先备份。在开发库执行 `db/02-demo.sql` 可加入一个虚构商品。新增 Operator 或 Viewer 时，先注册普通用户，然后由管理员使用 `PUT /api/admin/users/{id}/role?role=OPERATOR` 或 `VIEWER` 分配角色。
