# MallAgent 文档索引

> 本文件是 `docs/` 的唯一入口。新增文档必须在此登记；文档状态与实际代码不一致时，以代码和 `development-plan.md` 为准，并立即修正文档。

## 1. 单一事实来源

同一份事实只维护一处，其余文档只做引用，避免多份副本各自漂移。

| 内容 | 位置 | 说明 |
| --- | --- | --- |
| 开发规范 | [`../CLAUDE.md`](../CLAUDE.md) | 规范唯一来源。`docs/` 不复制第二份，Claude Code 也会自动加载根目录该文件 |
| 快速开始与配置项 | [`../README.md`](../README.md) | 环境要求、启动方式、环境变量、接口速查 |
| 部署与浏览器验收 | [`deployment.md`](deployment.md) | Windows 脚本、Docker、端口、日志、浏览器验收步骤 |
| Kubernetes 部署 | [`kubernetes.md`](kubernetes.md) | Namespace、StatefulSet、Flyway Job、双副本、探针与验收 |
| 阶段计划与验收标准 | [`development-plan.md`](development-plan.md) | 阶段划分、交付物、事务/幂等/并发矩阵、已确认决策 |
| 学习路线 | [`learning-roadmap.md`](learning-roadmap.md) | 每阶段该掌握什么、如何自测 |
| 需求范围 | [`requirements.md`](requirements.md) | 角色、用例、MVP 边界、非功能需求 |

## 2. 文档清单

| 文档 | 内容 | 状态 | 产出 / 更新时点 |
| --- | --- | --- | --- |
| [`development-plan.md`](development-plan.md) | 阶段划分、各阶段交付与验收、事务幂等矩阵、设计决策、验收记录与技术债 | ✅ 已维护 | 阶段调整时 |
| [`requirements.md`](requirements.md) | 需求规格：角色、功能范围、非功能需求、非目标 | ✅ 已建档 | 范围变化时 |
| [`learning-roadmap.md`](learning-roadmap.md) | 六条技术主线、阶段学习产出、自测问题 | ✅ 已建档 | 每阶段完成后补充 |
| [`product-module.md`](product-module.md) | 阶段 2 商品模块设计：数据模型、状态机、缓存、API | ✅ 已维护 | 模块变更时 |
| [`architecture.md`](architecture.md) | 多 Maven 模块、Gateway/Nacos 运行形态、模块边界、依赖规则、部署形态 | ✅ 已维护（2026-11-18） | 架构变化时 |
| [`database.md`](database.md) | 表清单、索引与唯一约束、审计字段约定 | ✅ 已维护 | 每阶段增量 |
| [`api-design.md`](api-design.md) | 路径与命名规约、错误码清单、分页、幂等头、鉴权约定 | ✅ 已维护 | 每阶段增量 |
| [`test-plan.md`](test-plan.md) | 测试分层、并发与幂等用例、验收命令 | ✅ 已维护 | 每阶段增量 |
| [`modules/cart.md`](modules/cart.md) | 阶段 3 购物车设计：数据模型、幂等、并发、直接查 MySQL | ✅ 已维护 | 模块变更时 |
| [`modules/inventory.md`](modules/inventory.md) | 阶段 4 库存设计：两表、五类流水、行锁、整单回补、findStocks、权限与错误码 | ✅ 已维护（2026-11-02） | 模块变更时 |
| [`modules/order.md`](modules/order.md) | 阶段 6 MVP 订单：购物车下单、库存锁定、列表/详情、取消、幂等与并发 | ✅ 已维护（2026-11-02） | 模块变更时 |
| [`modules/payment.md`](modules/payment.md) | 阶段 7 MVP 模拟支付：支付成功、库存扣减、重复支付幂等、订单状态联动 | ✅ 已维护（2026-11-02） | 模块变更时 |
| `business-flows.md` | 下单、支付、取消、超时关闭、退款等流程与状态机 | 📝 待补 | 阶段 6 前出草案，6–9 补全 |
| `modules/<模块>.md` | 后续模块设计（优惠券、物流、售后） | ⏳ 随阶段 | 各阶段设计确认时 |
| [`deployment.md`](deployment.md) | Windows 一键启停、Docker 多阶段构建、Nginx 代理、端口与浏览器验收 | ✅ 已维护（2026-11-06） | 部署方式变化时 |
| [`kubernetes.md`](kubernetes.md) | K8s 资源结构、Flyway Job、双副本、探针、优雅停机、故障与滚动更新验收 | ✅ 已维护（2026-11-14） | K8s 部署变化时 |
| `operations.md` | 运维手册：日志与 traceId、常见故障排查、备份与恢复 | ⏳ 计划中 | 阶段 11 |
| `retrospective.md` | 项目复盘：设计得失、踩坑记录、可改进项 | ⏳ 计划中 | 阶段 11 |

状态说明：✅ 已有并维护；📝 已确定但未编写；⏳ 待对应阶段产出。

## 3. 微服务改造文档

> 状态：Phase 0–5.1 已完成（2026-11-18 至 2026-11-19）。当前请求链路为 `Vue 3 → Nginx → mall-gateway → lb://mall-user / lb://mall-product / lb://mall-inventory / lb://mall-app`；用户/商品/库存各自独立 schema，交易/支付/售后/内容仍在 `mallagent`。Phase 6（trade）已完成；Phase 7（payment）尚未开始。

| 文档 | 内容 |
| --- | --- |
| [`microservices/current-architecture-analysis.md`](microservices/current-architecture-analysis.md) | 现有架构、模块职责、跨模块调用、事务/Redis/MQ/认证/测试现状 |
| [`microservices/module-dependency-analysis.md`](microservices/module-dependency-analysis.md) | 模块依赖矩阵、API 契约目录、服务边界评估与调整建议 |
| [`microservices/target-architecture.md`](microservices/target-architecture.md) | 目标服务划分、版本矩阵、网关/Nacos/安全/部署设计 |
| [`microservices/database-split-design.md`](microservices/database-split-design.md) | 7 schema/26 表拆分、Flyway 重组、数据迁移与回滚 |
| [`microservices/distributed-consistency-design.md`](microservices/distributed-consistency-design.md) | 下单/支付/取消/售后 Saga/TCC、幂等、Outbox、对账 |
| [`microservices/migration-plan.md`](microservices/migration-plan.md) | Phase 0–10 分阶段迁移、文件范围、验证、风险与回滚 |
| [`microservices/acceptance-checklist.md`](microservices/acceptance-checklist.md) | 全局门禁、每阶段验收命令与通过标准、最终签字 |
| [`microservices/architecture-decisions.md`](microservices/architecture-decisions.md) | 已确认的 ADR：服务划分、RS256/权限版本、数据库、一致性、版本矩阵 |
| [`microservices/baseline-report.md`](microservices/baseline-report.md) | Phase 0 真实环境、测试、运行与依赖烟测结果 |
| [`microservices/phase1-report.md`](microservices/phase1-report.md) | Phase 1 多模块化结果、模块依赖、API/测试/部署验收与回滚 |
| [`microservices/phase2-report.md`](microservices/phase2-report.md) | Phase 2 Gateway/Nacos 部署、路由、Trace、安全边界、测试与故障恢复 |
| [`microservices/phase3-report.md`](microservices/phase3-report.md) | Phase 3 user/auth 拆分、RS256、Redis 权限版本、Feign 服务身份、数据迁移/回滚演练与验收 |
| [`microservices/phase3-review.md`](microservices/phase3-review.md) | Phase 3 安全补充检查：权限版本竞态、管理端权威校验、服务令牌 target/allowlist |
| [`microservices/phase4-report.md`](microservices/phase4-report.md) | Phase 4 product 拆分、8 表 schema、Feign、E2E、故障恢复与 Phase 5 计划 |
| [`microservices/phase5-report.md`](microservices/phase5-report.md) | Phase 5 inventory 拆分、状态机、Outbox/RabbitMQ、Saga、E2E 与故障注入 |
| [`microservices/inventory-state-machine.md`](microservices/inventory-state-machine.md) | 库存预留/确认/释放/回补状态机与幂等 |
| [`microservices/order-saga-design.md`](microservices/order-saga-design.md) | 订单/支付/取消/售后 Saga 与恢复 |
| [`microservices/reliable-message-design.md`](microservices/reliable-message-design.md) | RabbitMQ 拓扑、Outbox、消费幂等 |
| [`microservices/reconciliation-design.md`](microservices/reconciliation-design.md) | 订单意图/库存状态补偿与对账 |
| [`microservices/phase5-fault-injection-report.md`](microservices/phase5-fault-injection-report.md) | Phase 5 故障注入矩阵与未执行项 |
| [`microservices/phase5.1-report.md`](microservices/phase5.1-report.md) | Phase 5.1 精确故障窗口、售后回补状态与 pair 密钥 |
| [`microservices/phase5.1-fault-injection-report.md`](microservices/phase5.1-fault-injection-report.md) | Phase 5.1 故障矩阵与剩余风险 |
| [`microservices/service-authentication-design.md`](microservices/service-authentication-design.md) | caller-target pair HMAC、nonce 与边界 |
| [`microservices/phase6-report.md`](microservices/phase6-report.md) | Phase 6 交易服务拆分、支付协调、Outbox、迁移与 E2E |
| [`microservices/migration-progress.md`](microservices/migration-progress.md) | Phase 0–10 状态、验收证据、提交与遗留问题 |

## 4. 每阶段文档门禁

阶段验收时，除 `development-plan.md` 第 4 节的功能验收项外，还必须逐项确认：

- [ ] `database.md` 已登记本阶段新增表、索引与唯一约束
- [ ] `api-design.md` 已登记本阶段新增接口、错误码与权限码
- [ ] `modules/<模块>.md` 已写明数据模型、状态机、事务边界、幂等键、并发策略
- [ ] `test-plan.md` 已登记本阶段新增的并发、幂等或重复请求用例
- [ ] `business-flows.md` 已同步受影响的业务流程（阶段 6 起生效）
- [ ] `learning-roadmap.md` 已补充本阶段的自测问题与实际收获
- [ ] 本索引的状态列已更新

## 5. 编写约定

- 全部使用 Markdown，中文书写，文件名为小写英文短横线或下划线连接。
- 每份文档开头注明适用范围与对应阶段；设计变更时同步修改“最后更新”说明。
- 文档中的表名、接口路径、错误码必须与代码一致；不确定时先查代码再写。
- 计划性调整（阶段范围、顺序、验收标准）先改 [`development-plan.md`](development-plan.md)，再改本索引。
- 不在 `docs/` 中记录密钥、密码、Token 或完整连接串。
