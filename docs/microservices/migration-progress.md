# 微服务迁移进度

> 最后更新：2026-11-18
> 分支：`feature/microservices`
> 迁移前基线 tag：`pre-microservices-2026-11-18`
> Phase 0 完成 tag：`phase0-complete-2026-11-18`
> 规则：每个阶段通过验收后才能进入下一阶段；测试与压测结果必须真实，禁止编造。

---

## 1. 阶段状态总览

| 阶段 | 内容 | 状态 | 验收日期 | 提交/证据 |
| --- | --- | --- | --- | --- |
| Phase 0 | 基线、版本烟测、文档 | ✅ 完成（待技术负责人签字） | 2026-11-18 | 见第 2 节 |
| Phase 1 | 多 Maven 模块化，仍单 JAR | ⬜ 未开始 | - | - |
| Phase 2 | Gateway + Nacos，单体在后 | ⬜ 未开始 | - | - |
| Phase 3 | 拆分 product | ⬜ 未开始 | - | - |
| Phase 4 | 拆分 user/auth（RS256 + Redis 版本） | ⬜ 未开始 | - | - |
| Phase 5 | 拆分 inventory + Saga | ⬜ 未开始 | - | - |
| Phase 6 | 拆分 trade（cart + order） | ⬜ 未开始 | - | - |
| Phase 7 | 拆分 payment | ⬜ 未开始 | - | - |
| Phase 8 | 拆分 aftersale | ⬜ 未开始 | - | - |
| Phase 9 | 拆分 content | ⬜ 未开始 | - | - |
| Phase 10 | 退役单体 + Outbox/MQ + 加固 | ⬜ 未开始 | - | - |

状态图例：✅ 完成；🟡 进行中；⬜ 未开始；❌ 阻塞。

---

## 2. Phase 0 记录

### 2.1 目标

- 保护现有 Git 工作区，建立可回滚基线。
- 解决 `CLAUDE.md` 中与微服务迁移冲突的历史约束。
- 实际执行后端/前端测试，建立运行基线。
- 验证 Spring Boot 3.5.16 + Spring Cloud 2025.0.0 + SCA 2025.0.0.0 + Nacos 3.0.3。
- 更新设计文档，新增 `architecture-decisions.md`、`baseline-report.md`、本文件。

### 2.2 完成项

| 项 | 结果 |
| --- | --- |
| Git 工作区检查 | 完成；未执行破坏性命令 |
| 未跟踪文件分类 | K8s/部署/Flyway 入口纳入基线；`.env`/`.env.k8s` 保持忽略 |
| 迁移分支 | `feature/microservices` |
| 迁移前 tag | `pre-microservices-2026-11-18` |
| `CLAUDE.md` | 已解除禁止微服务/Gateway/Nacos 的旧约束；新增迁移长期约束 |
| 后端测试 | `mvn clean verify`：168/168，0 失败/错误/跳过，4:42，BUILD SUCCESS |
| 前端测试 | `npm test`：4 文件、13 测试通过 |
| 前端构建 | `npm run build`：成功，1.61s |
| 原应用启动 | 18080 端口启动，健康检查 database/redis/rabbitmq 均 UP |
| 核心业务冒烟 | 商品列表 60 条；注册/登录；`/users/me`；购物车 |
| Nacos 3.0.3 | 认证初始化/登录/配置发布/读取/服务注册/发现成功 |
| Gateway | 路由 provider/consumer 成功；WebFlux 无 Servlet Web 依赖 |
| OpenFeign + LoadBalancer | consumer 调用 provider 成功 |
| 版本矩阵 | 见 `architecture-decisions.md` 第 7 节 |
| 设计文档 | 已更新/新增 |

### 2.3 提交

| 提交 | 说明 |
| --- | --- |
| `679eb63` | 纳入既有 K8s 部署、K8s 文档、部署脚本、Flyway 迁移入口 |
| `c3be978` | 纳入微服务架构分析与设计文档，更新 `docs/README.md` |
| `d8d1ef4` | 更新 `CLAUDE.md`、架构决策、基线报告、进度与设计文档 |

### 2.4 证据位置

| 内容 | 位置 | 是否提交 |
| --- | --- | --- |
| 后端测试原始日志 | `scripts/baseline/backend-test.log` | 否（`*.log` 忽略） |
| 前端测试/构建日志 | `scripts/baseline/frontend-*.log` | 否 |
| 应用启动日志 | `scripts/baseline/app-startup.log` | 否 |
| 依赖树 | `scripts/baseline/dependency-tree-*.log` | 否 |
| 烟测工程 | `.run/cloud-smoke/` | 否（`.run/` 忽略） |
| 汇总报告 | `docs/microservices/baseline-report.md` | 是 |

### 2.5 遗留问题

| 问题 | 影响 | 处理 |
| --- | --- | --- |
| Docker Hub 直连不可用 | 本地拉取 Nacos 镜像失败 | 使用 `docker.m.daocloud.io`；Phase 2 固化镜像站/离线镜像说明 |
| 无 Maven Wrapper | 依赖本机 Maven 3.10.0 | Phase 1 可补 Wrapper；不阻塞 |
| 测试数文档旧记录 167 | 与实测 168 不一致 | 已在基线报告澄清；后续文档以 168 为准 |
| Nacos 3.0.3 无默认密码 | 首次需初始化 | 本地烟测已初始化；Phase 2 在 Compose 中提供初始化步骤 |
| RS256 切换会失效旧 Token | 用户体验短暂中断 | Phase 4 维护窗口内切换；前端 401 跳登录 |
| Redis 版本缓存 ≤10 分钟陈旧窗口 | 高敏感操作可能延迟失效 | 高敏感接口强制内省；版本同步 Outbox/重试 |

---

## 3. Phase 1 计划（未开始）

- 目标：多 Maven 模块化，仍打成一个 `mall-app` JAR；行为/API/数据库不变。
- 关键交付：parent POM、`mall-common-core/web`、`mall-api-*`、8 个业务模块、测试迁移。
- 验证：`mvn clean verify` 168 个测试通过；OpenAPI diff 为空；前端构建/页面不变。
- 回滚：回到 `pre-microservices-2026-11-18` 或 Phase 0 完成 tag。
- 详细步骤见 `migration-plan.md` Phase 1。

---

## 4. 变更记录

| 日期 | 阶段 | 变更 |
| --- | --- | --- |
| 2026-11-18 | Phase 0 | 建立迁移分支/tag；完成基线与版本烟测；更新 CLAUDE.md；新增架构决策/基线报告/进度文档 |
