# Phase 0 基线报告

> 执行日期：2026-11-18
> 执行分支：`feature/microservices`
> 迁移前基线 tag：`pre-microservices-2026-11-18`
> 执行范围：仅 Phase 0；未拆分、未重写业务代码。
> 结论：**Phase 0 通过**（等待技术负责人最终签字）。所有命令与结果均为本机实际执行，未编造。

---

## 1. 环境版本

| 组件 | 版本 | 来源 |
| --- | --- | --- |
| OS | Windows 11 10.0.26200 | `OS Version` |
| JDK | 21.0.10 (Oracle) | `java -version` |
| Maven | 3.10.0 | `mvn -v` |
| Node.js | 24.15.0 | `node -v` |
| npm | 11.12.1 | `npm -v` |
| Vitest | 2.1.9 | `npm test` 输出 |
| Docker | 29.7.2 | `docker version` |
| Docker Compose | 5.3.1 | `docker compose version` |
| MySQL | 8.0（Compose） | 容器健康 |
| Redis | 7-alpine（Compose） | 容器健康 |
| RabbitMQ | 3.13-management（Compose） | 容器健康 |
| Nacos Server（烟测） | 3.0.3 | Docker 镜像 |
| Spring Boot | 3.5.16 | POM / 启动日志 |
| Spring Cloud | 2025.0.0 | 烟测 BOM |
| Spring Cloud Alibaba | 2025.0.0.0 | 烟测 BOM |
| Nacos Client | 3.0.3 | `dependency:tree` |

项目没有 Maven Wrapper（无 `mvnw`/`mvnw.cmd`），使用本机 Maven 3.10.0。

---

## 2. Git 工作区与基线

### 2.1 执行前状态

- 分支：`main`
- 已跟踪修改：`docs/README.md`
- 未跟踪文件：
  - `docs/kubernetes.md`
  - `docs/microservices/`（本次设计文档）
  - `k8s/`（10 个清单）
  - `scripts/create-k8s-secret.ps1`、`scripts/deploy-k8s.ps1`
  - `src/main/java/com/mallagent/bootstrap/migration/FlywayMigrationApplication.java`
- 已忽略：`.env`、`.env.k8s`、`.idea/`

### 2.2 敏感文件处理

- `.env`、`.env.k8s` 均被 `.gitignore` 忽略，**未加入 Git**。
- K8s 清单使用 `secretKeyRef`，没有硬编码密码。
- `scripts/create-k8s-secret.ps1` 使用 `RandomNumberGenerator` 生成随机值，写入被忽略的 `.env.k8s`。
- `docs/kubernetes.md` 中的密码位置为占位符。
- 未执行 `git reset --hard`、`git clean -fd` 或任何破坏性操作。
- 未删除、覆盖用户未提交文件。

### 2.3 基线提交

| 提交 | 内容 |
| --- | --- |
| `679eb63` | 纳入既有 K8s 部署清单、K8s 文档、部署脚本、Flyway 迁移入口 |
| `c3be978` | 纳入微服务架构分析与设计文档，更新 `docs/README.md` |
| tag `pre-microservices-2026-11-18` | 上述两个提交之后的迁移前基线 |

> 基线包含既有 K8s/部署文件与设计文档；不包含 `.env`/`.env.k8s`。回滚方式：`git switch main` 或 `git checkout pre-microservices-2026-11-18`（只读查看）。

---

## 3. 后端测试基线

### 3.1 执行命令

```bash
docker compose up -d --wait mysql redis rabbitmq

export MYSQL_HOST=localhost
export MYSQL_PORT=3307
export MYSQL_USER=mallagent
export MYSQL_PASSWORD=<from .env>
mvn clean verify
```

测试 profile：`src/test/resources/application-test.yml`。
测试库：`mallagent_test`（已存在 27 张表：26 张业务表 + `flyway_schema_history`）。
开发库：`mallagent`，Flyway 当前版本 V16。

### 3.2 实际结果

```text
Tests run: 168, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
Total time: 04:42 min
```

- 32 个测试类 + 5 个抽象基类。
- 源码扫描的 168 个 `@Test` 与实测一致；README/CLAUDE 原记录 167 已过时，Phase 0 后以 **168** 为准。
- 未删除、跳过或修改任何测试。
- 未修改业务规则。

### 3.3 日志

本机日志：`scripts/baseline/backend-test.log`（`.gitignore` 忽略 `*.log`，不提交）。
关键记录：`scripts/baseline/` 目录保留原始输出供技术负责人复核。

---

## 4. 前端测试与构建基线

### 4.1 依赖安装

```bash
cd frontend
npm ci --no-audit --no-fund
# added 92 packages in 31s
```

### 4.2 测试

```bash
npm test
```

结果：

```text
Test Files  4 passed (4)
Tests       13 passed (13)
Duration    524ms
```

### 4.3 构建

```bash
npm run build
```

结果：`✓ built in 1.61s`，`frontend/dist` 生成成功。
日志：`scripts/baseline/frontend-test.log`、`frontend-build.log`（不提交）。

---

## 5. 原有业务运行基线

### 5.1 启动

```bash
SERVER_PORT=18080 MANAGEMENT_PORT=18081 \
MYSQL_HOST=127.0.0.1 MYSQL_PORT=3307 MYSQL_USER=mallagent MYSQL_PASSWORD=<from .env> \
REDIS_HOST=127.0.0.1 REDIS_PORT=6379 REDIS_DATABASE=0 \
RABBITMQ_HOST=127.0.0.1 RABBITMQ_PORT=5672 RABBITMQ_USER=mallagent RABBITMQ_PASSWORD=<from .env> \
JWT_SECRET=<from .env> ADMIN_INIT_PASSWORD=<from .env> \
java -jar target/mallagent-0.0.1-SNAPSHOT.jar
```

启动结果：`Started MallAgentApplication in 6.747 seconds`。

### 5.2 健康检查

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "status": "UP",
    "application": "mallagent",
    "components": {
      "database": "UP",
      "redis": "UP",
      "rabbitmq": "UP"
    }
  }
}
```

### 5.3 核心业务冒烟

| 场景 | 结果 |
| --- | --- |
| `GET /api/v1/products?pageNum=1&pageSize=2` | 200，`total=60`，返回演示商品 |
| `POST /api/v1/auth/register` | 200，返回 Access/Refresh Token |
| `GET /api/v1/users/me` | 200，返回用户 ID、`roles=["CUSTOMER"]`、`permissions=[]` |
| `GET /api/v1/cart` | 200，返回空购物车结构 |
| Flyway | 启动时检查 `mallagent` 库，当前 V16 |
| 管理端初始化 | 已存在 admin，不重置密码 |

> 未使用现有 admin 密码做登录（未知历史密码）；使用新注册用户验证认证链路，避免修改/重置现有账号。

---

## 6. 微服务依赖版本烟测

### 6.1 烟测工程

位置：`.run/cloud-smoke/`（`.run/` 已被 `.gitignore` 忽略，不提交）。
模块：

- `smoke-provider`：Spring MVC + Nacos Discovery/Config + Actuator。
- `smoke-consumer`：Spring MVC + Spring Security + Validation + OpenFeign + LoadBalancer + Nacos Discovery/Config。
- `smoke-gateway`：Spring Cloud Gateway（WebFlux）+ Nacos Discovery/Config + LoadBalancer + Actuator + Redis Reactive。

Nacos Server：`docker.m.daocloud.io/nacos/nacos-server:v3.0.3`，standalone，认证开启；端口映射 `18848:8848`、`19848:9848`、`18849:8080`。

### 6.2 Nacos 认证与配置

| 验证项 | 结果 |
| --- | --- |
| Nacos 3.0.3 启动 | 成功，`/nacos/v3/admin/core/state` 返回 `version=3.0.3` |
| 管理员初始化 | `POST /nacos/v3/auth/user/admin` 成功（本地临时密码，未提交） |
| 登录 | `POST /nacos/v3/auth/user/login` 返回 `accessToken` |
| 配置发布 | `POST /nacos/v1/cs/configs` 成功 |
| 配置读取 | `GET /nacos/v1/cs/configs` 返回 `smoke.value=from-nacos` |
| 客户端配置加载 | provider/consumer/gateway 均读取到 `nacosValue=from-nacos` |
| 服务注册 | `smoke-provider`、`smoke-consumer` 注册成功 |
| 服务发现 | consumer 通过 Feign 调用 provider 成功；Gateway 通过 `lb://` 路由成功 |

### 6.3 功能验证

| 验证项 | 请求 | 结果 |
| --- | --- | --- |
| Provider 直连 | `GET :19081/hello?name=direct` | `nacosValue=from-nacos` |
| Feign + LoadBalancer | `GET :19082/call?name=feign` | consumer 成功调用 provider |
| Gateway 路由 provider | `GET :19080/provider/hello?name=gateway` | 200，provider 响应 |
| Gateway 路由 consumer | `GET :19080/consumer/call?name=gateway` | 200，consumer→provider 链路成功 |
| Actuator | 三个服务 `/actuator/health` | 200 |
| Spring Security | consumer 启动并加载 SecurityFilterChain | 成功 |
| Jackson/Validation | 三个服务启动、JSON 序列化 | 成功 |
| WebFlux/Servlet 边界 | gateway 依赖树 | 有 `spring-boot-starter-webflux`，无 `spring-boot-starter-web`、无 Tomcat Servlet 容器 |

### 6.4 依赖树关键版本

| 依赖 | 版本 |
| --- | --- |
| `spring-cloud-gateway-server` | 4.3.0 |
| `spring-cloud-openfeign-core` | 4.3.0 |
| `spring-cloud-starter-loadbalancer` | 4.3.0 |
| `spring-cloud-alibaba-*` | 2025.0.0.0 |
| `nacos-client` | 3.0.3 |
| `spring-security-*` | 6.5.11 |
| `spring-boot-starter-webflux` | 3.5.16 |

日志：`scripts/baseline/dependency-tree-gateway.log`、`dependency-tree-consumer.log`、`dependency-tree-provider.log`（不提交）。

### 6.5 发现

1. Spring Cloud Gateway 4.3.0 对 `spring.cloud.gateway.routes` 给出兼容警告，推荐新键 `spring.cloud.gateway.server.webflux.routes`。最终配置已按新键记录，Phase 2 起使用新键。
2. Gateway 依赖树包含 `tomcat-embed-el`（表达式解析），但不包含 `spring-boot-starter-web` 或 Tomcat Servlet 容器，WebFlux 边界正确。
3. Nacos 3.0.3 默认无可用管理员密码，必须首次初始化；客户端使用 `username/password` 登录，配置/注册均成功。
4. Docker Hub 直连不可用；Nacos 镜像通过 `docker.m.daocloud.io` 获取。该镜像站只影响本地拉取，不改变版本。

---

## 7. 阻塞与风险

| 项 | 状态 | 说明 |
| --- | --- | --- |
| Docker Hub 直连失败 | 已绕过 | Nacos 3.0.3 通过 daocloud 镜像拉取；项目已有镜像站参数 |
| 无 Maven Wrapper | 已记录 | 使用 Maven 3.10.0；Phase 1 可考虑补 Wrapper |
| 测试数 167 vs 168 | 已澄清 | 实测 168，文档旧记录 167 |
| Flyway GitHub 元数据 401 | 非阻塞 | Maven 警告，不影响构建/测试 |
| 现有测试库非空 | 已接受 | 测试用唯一后缀隔离；未清理数据库 |
| Nacos 本地临时密码 | 仅本地 | 烟测工程在 `.run/`（忽略），未提交；不是生产密钥 |
| 工作区未跟踪文件 | 已处理 | K8s/部署/Flyway 入口已纳入基线；`.env*` 未提交 |
| `CLAUDE.md` 旧约束冲突 | 已解决 | 已解除禁止微服务/Gateway/Nacos 的约束，增加迁移长期约束 |

**未解决的阻塞问题：无。**
需要技术负责人确认的风险：本地 Nacos 镜像依赖镜像站；Phase 4 切换 RS256 时旧 Token 失效需要维护窗口。

---

## 8. 基线验收对照

| 验收条件 | 结果 |
| --- | --- |
| 工作区状态及未跟踪文件妥善处理 | ✅ 已分类、已提交代码/文档，敏感文件忽略 |
| Git 迁移基线及回滚方案 | ✅ 分支 + tag + 提交记录 |
| `CLAUDE.md` 冲突解决 | ✅ 已更新 |
| 后端/前端测试实际执行并记录 | ✅ 168/168、13/13 |
| 原有业务运行基线 | ✅ 健康检查 + 商品 + 注册/登录 + 购物车 |
| 依赖版本兼容性烟测 | ✅ Gateway/Nacos/Feign/LB/Config/Auth/Actuator |
| 架构文档更新 | ✅ 本次提交 |
| 阻塞问题解决或明确接受 | ✅ 无未解决阻塞 |

---

## 9. 复现命令

```bash
# 基础设施
docker compose up -d --wait mysql redis rabbitmq

# 后端
MYSQL_HOST=localhost MYSQL_PORT=3307 MYSQL_USER=mallagent MYSQL_PASSWORD=<secret> mvn clean verify

# 前端
cd frontend
npm ci --no-audit --no-fund
npm test
npm run build
```

烟测工程与日志位于 `.run/cloud-smoke/`、`scripts/baseline/`；两者均被 Git 忽略，不进入基线提交。
