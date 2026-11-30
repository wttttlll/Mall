# Phase 6 执行报告：交易服务独立拆分

> 日期：2026-11-19
> 分支：`feature/microservices`
> 结论：`mall-trade-service` 已独立承接 cart/order/timeout/Outbox/Saga；支付/售后仍在 mall-app，通过 Feign 协调；真实 E2E、超时、支付取消竞态、OpenAPI 和 Compose 通过。实际开发数据迁移未执行。

## 1. 实际架构

```text
Nginx -> Gateway -> mall-user / mall-product / mall-inventory / mall-trade / mall-app
```

- `mall-trade`：购物车、订单、订单创建意图、库存预留/释放、超时关闭、Outbox、订单对账。
- `mall-app`：支付、售后、收藏/评价、内容；不再包含 cart/order 实现。
- 支付通过 Feign 调用 trade 内部订单接口；售后通过 Feign 读取订单快照。
- 库存确认仍由支付 Outbox -> RabbitMQ -> inventory 完成；order 状态通过 trade 内部接口回写。

## 2. 交易数据库

`mall_trade` schema：

- `cart_item`、`cart_idempotency`；
- `order_info`、`order_item`；
- `order_creation_intent`；
- `outbox_event`。

Flyway V1–V7。`mall_trade` 账号只授权本 schema；`mallagent`/`stock`/`product` 互访 1142。

## 3. 订单/购物车迁移

- 原 `mall-trade` 实现复用，未复制 Controller/Service/Mapper。
- 新增 `mall-trade-service` 启动器、Security/MyBatis/Flyway/Feign/Outbox。
- 生产 `mall-app` 移除 `mall-trade` 实现依赖，仅保留 test-scope 本地交易用于原有回归。
- 生产 JAR 不包含 order/cart Controller/Service/Mapper，只保留 `mall-api-trade` 契约。

## 4. 支付/取消协调

- 支付仍在 mall-app。支付本地事务写支付单，通过 `OrderPaymentClient` 调用 trade：
  - 读取订单支付视图；
  - 标记 PAID（trade 行锁 + 条件更新）；
  - trade 设置 `inventory_status=PENDING_CONFIRM`。
- 取消仍在 trade；与支付共享 trade 订单行锁，并发只允许一个成功。
- 实测真实并发：支付 409「已取消订单不能支付」、取消 200；订单 CANCELLED。
- 支付后 app Outbox 执行库存确认并回写 trade `CONFIRMED`；发货要求 CONFIRMED。

## 5. 支付/售后 Feign

- 新增 `OrderPaymentClient`、`OrderAfterSaleQueryClient`、`OrderReviewQueryClient`、`TradeOrderStatusClient`。
- app 侧 adapter 实现原 API，trade 内部 Controller 提供服务令牌保护的内部接口。
- 售后完成仍在 app，退款/回补 Outbox 保留；订单快照通过 Feign 读取。

## 6. 库存一致性

- 下单 Reserve 在 trade 本地订单事务前；订单意图持久化；Release/Confirm Outbox 在 trade。
- 支付确认由 app Outbox；库存确认后回写 trade 状态；未 CONFIRMED 不允许发货。
- 超时关闭由 trade 定时扫描；释放通过 trade Outbox/库存服务。
- 实测超时：订单 CANCELLED，锁定库存释放。

## 7. 测试结果

```text
mall-common-security   8
mall-user              4
mall-user-service     13
mall-product-service  25
mall-inventory-service 13
mall-gateway           9
mall-app             135
合计                 206（最终请求绑定单测 8 个单独通过；最后一次调整后全量未重跑）
Failures 0, Errors 0, Skipped 0
BUILD SUCCESS
```

mall-app 测试使用 test-scope 本地 trade/inventory 实现保留原业务断言；真实远程链路由 trade E2E/库存测试覆盖。

前端 13/13，build 成功（1.40s）。

## 8. E2E

标准/隔离环境经 Gateway：

- 注册/登录、商品、库存管理；
- 购物车、下单、库存预留；
- 支付、库存确认、发货、收货；
- 收藏、评价、售后、退款、库存回补；
- 取消、超时关闭、重复提交/幂等重试。

`phase1-e2e` PASS。超时使用新 SKU：stock 10→8 locked 2→0，订单 CANCELLED，PASS。

## 9. 支付/取消竞态

真实并发结果：仅取消成功，支付返回 409；订单 CANCELLED，无错误 PAID 状态。迟到支付由 trade 状态条件更新拒绝。

## 10. 数据迁移与回滚演练

隔离演练：

```text
cart_item 4/4, order_info 24/24, order_item 25/25,
intent 2/2, outbox 7/7, amount diff 0.00
```

回滚演练：修改 rehearsal 订单金额后反向复制，目标旧库副本读回修改值，订单数保持 24。

实际开发数据未迁移；未执行破坏性切换。

## 11. 依赖边界与数据库隔离

- 生产 app JAR 无 trade 实现类。
- trade 只访问 `mall_trade`；跨 schema 1142。
- 库存/商品/用户通过 Feign；库存命令通过 RabbitMQ。

## 12. OpenAPI

user + product + inventory + trade + app 合并：

- 公开路径 **66**；
- added/removed/changed=0；
- 无重复路径/Schema 冲突。

## 13. Docker Compose

新增 `trade` 服务：

- `mall_trade` 独立账号；
- Nacos 注册；
- RabbitMQ/Outbox；
- 仅挂载公钥；
- 无宿主端口；
- 健康检查。

组件：mysql/redis/rabbitmq/nacos/backend/user/product/inventory/trade/gateway/frontend，全部 healthy。

## 14. Phase 5.1 遗留补强

- 服务令牌已绑定 method/path（含 query）/body SHA-256；单测覆盖修改方法/路径/body 失败。最后一次调整后未重跑全量 E2E（用户要求停止测试）。
- Outbox lease_token fence、mandatory return 保留；Phase 5.1 精确窗口报告。
- 生产 stale 阈值默认 60s，测试可配置；订单意图恢复使用 stale+operation。
- Publisher 多实例精确竞争、mandatory unroutable 仍未做真实 kill/路由注入，已记录。

## 15. 已知风险

- 支付本地事务仍通过 Feign 调 trade markPaid，未完全改为独立支付协调 Saga；支付记录提交与订单 PAID 存在极小窗口。
- app 测试使用 test-scope 本地 trade；真实跨服务链路由 E2E 覆盖。
- 实际数据迁移/K8s 未做。
- trade 无独立服务层单元测试；继承原模块业务测试。
- 标准 Compose 混合历史开发数据与演示数据。
- 售后回补状态仍由 app 持久化/对账，trade 不拥有售后。

## 16. Git 与回滚

最终提交/tag 在验收后创建。回滚到 `phase5.1-complete-2026-11-19`；Gateway 路由回 mall-app，停止 trade，旧库订单表保留。

## 17. Phase 7 计划

1. 支付服务独立 `mall-payment`，独立 schema/Flyway。
2. 支付记录/回调/退款 API 迁移；交易通过 Feign 协调。
3. 支付成功与订单 PAID 使用持久化支付意图/Outbox，彻底解除共享事务。
4. 迟到支付/退款/对账状态机。
5. 数据迁移/回滚、E2E、并发、故障注入、OpenAPI、Compose。
6. 不引入 XA/Seata。
