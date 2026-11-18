# Phase 0 基线证据

> 本目录只保留可复现说明；原始日志（`*.log`）和 PID 文件被 `.gitignore` 忽略，不提交。
> 执行日期：2026-11-18；分支：`feature/microservices`；迁移前 tag：`pre-microservices-2026-11-18`。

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
