# Phase 0 / Phase 1 / Phase 2 基线证据

> 本目录只保留可复现说明；原始日志（`*.log`）和 PID 文件被 `.gitignore` 忽略，不提交。
> 执行日期：2026-11-18；分支：`feature/microservices`；迁移前 tag：`pre-microservices-2026-11-18`。

## Phase 2 可执行检查

| 脚本 | 用途 |
| --- | --- |
| `check-gateway-boundaries.ps1` | 检查 Gateway 不含 Servlet/JDBC/MyBatis/MySQL/Flyway/Druid |
| `openapi-after-phase2.json` | Phase 2 mall-app OpenAPI（66 路径） |
| `../nacos/init-nacos.ps1` | Nacos 管理员/Namespace/配置初始化 |
| `../start-dev-gateway.ps1` | 本地 Gateway + mall-app + Vite |
| `../start-dev.ps1` | 本地单体兼容模式 |

```powershell
powershell -ExecutionPolicy Bypass -File scripts/baseline/check-gateway-boundaries.ps1
powershell -ExecutionPolicy Bypass -File scripts/nacos/init-nacos.ps1
node scripts/baseline/compare-openapi.mjs scripts/baseline/openapi-before-phase1.json scripts/baseline/openapi-after-phase2.json
```

Phase 2 E2E 复用 Phase 1 脚本，通过 `E2E_BASE` 指向 Gateway：

```bash
E2E_BASE=http://127.0.0.1:8080 E2E_ADMIN_PASSWORD=<local-admin-password> node scripts/baseline/phase1-e2e.mjs
```

## Phase 1 可执行检查

| 脚本 | 用途 |
| --- | --- |
| `check-module-dependencies.mjs` | 检查 Maven 模块依赖、禁止依赖、循环依赖 |
| `compare-openapi.mjs` | 对比 Phase 0 / Phase 1 OpenAPI |
| `phase1-e2e.mjs` | 真实业务闭环（注册→下单→支付→发货→收货→评价→售后→取消） |
| `phase1-timeout-e2e.mjs` | 超时取消与库存释放 |
| `openapi-before-phase1.json` | Phase 0 原应用 OpenAPI（66 路径） |
| `openapi-after-phase1.json` | Phase 1 本地 JAR OpenAPI |
| `openapi-after-phase1-docker.json` | Phase 1 Docker 镜像 OpenAPI |

```bash
node scripts/baseline/check-module-dependencies.mjs
node scripts/baseline/compare-openapi.mjs scripts/baseline/openapi-before-phase1.json scripts/baseline/openapi-after-phase1.json
E2E_ADMIN_PASSWORD=<local-admin-password> node scripts/baseline/phase1-e2e.mjs
```

> E2E 脚本使用专用数据库 `mallagent_phase1_e2e` 和 Redis database 2；密码只从环境变量读取，不写入仓库。

## 文件

| 文件 | 内容 | 是否提交 |
| --- | --- | --- |
| `README.md` | 本说明 | 是 |
| `backend-test.log` | `mvn clean verify` 原始输出 | 否（`*.log`） |
| `frontend-test.log` / `frontend-build.log` | 前端 Vitest/构建输出 | 否 |
| `app-startup.log` | 单体启动/健康检查/核心接口日志 | 否 |
| `cloud-smoke-build.log` | 烟测工程构建日志 | 否 |
| `dependency-tree-*.log` | Gateway/Consumer/Provider 依赖树 | 否 |
| `smoke-*.log` | Nacos/Feign/Gateway 烟测日志 | 否 |

烟测工程：`.run/cloud-smoke/`（已忽略，不提交）。

## 复现命令

```bash
# 基础设施
docker compose up -d --wait mysql redis rabbitmq

# 后端（密码从本地 .env 读取，不写入仓库）
MYSQL_HOST=localhost MYSQL_PORT=3307 MYSQL_USER=mallagent MYSQL_PASSWORD=<secret> mvn clean verify

# 前端
cd frontend
npm ci --no-audit --no-fund
npm test
npm run build
```

## 结果摘要

```text
后端：Tests run: 168, Failures: 0, Errors: 0, Skipped: 0
后端：BUILD SUCCESS，04:42 min
前端：4 文件、13 测试通过
前端：npm run build 成功（1.61s）
原应用：/api/v1/system/health -> database/redis/rabbitmq 均 UP
核心业务：商品 60 条；注册/登录、/users/me、购物车正常
烟测：Nacos 3.0.3 认证/配置/注册发现、Gateway、OpenFeign、LoadBalancer、Actuator 全部通过
```

详细说明见 [`docs/microservices/baseline-report.md`](../../docs/microservices/baseline-report.md)。

## 注意

- 不要提交 `.env`、`.env.k8s`、真实密码、JWT 私钥、Token 或完整连接串。
- 原始日志可能包含本地用户名/路径/测试数据，仅用于本机排查。
- 烟测工程的 Nacos 密码是本地临时值，不是生产密钥；不要复制到正式配置。
