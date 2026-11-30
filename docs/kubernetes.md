# MallAgent Kubernetes 部署与双副本验证

> 适用范围：Phase 3。目标是在 Docker Desktop Kubernetes（单节点）上验证后端双副本、Flyway 独立 Job、探针、优雅停机和滚动更新。不包含 Helm、Ingress、Service Mesh、Prometheus/Grafana、CI/CD。

## 1. 拓扑

```text
Namespace mallagent
├── StatefulSet mysql (1) ── PVC 2Gi
├── StatefulSet redis (1) ── PVC 1Gi（AOF）
├── StatefulSet rabbitmq (1) ── PVC 1Gi
├── Job mallagent-flyway-migrate
├── Deployment mallagent-backend-bootstrap (1，一次性)
├── Deployment mallagent-backend (2)
├── Deployment mallagent-frontend (2)
├── Service mysql/redis/rabbitmq (Headless)
├── Service backend (8080, ClusterIP)
├── Service backend-management (8081, ClusterIP，仅内部/端口转发)
├── Service frontend (NodePort 30088)
└── PodDisruptionBudget mallagent-backend-pdb (minAvailable=1)
```

K8s 使用独立 PVC 和数据库，不读写 Docker Compose 的数据卷。

## 2. 前置条件

- Docker Desktop 已启用 Kubernetes（Settings → Kubernetes → Enable Kubernetes）。
- `kubectl config current-context` 能正常返回，`kubectl get nodes` 为 Ready。
- Docker Desktop 默认 StorageClass 可用（`kubectl get storageclass`）。
- 本地能构建 `mallagent-backend` / `mallagent-frontend` 镜像，且 Kubernetes 节点能看到本地镜像。

> 本机网络无法直接访问 Docker Hub。Docker Desktop Kubernetes 首次启动需要 `kindest/node:v1.36.1`、`envoyproxy/envoy:v1.36.7` 等镜像；可从可访问的镜像站预拉取后打回原名：
>
> ```powershell
> docker pull docker.m.daocloud.io/kindest/node:v1.36.1
> docker tag docker.m.daocloud.io/kindest/node:v1.36.1 kindest/node:v1.36.1
> docker pull docker.m.daocloud.io/envoyproxy/envoy:v1.36.7
> docker tag docker.m.daocloud.io/envoyproxy/envoy:v1.36.7 envoyproxy/envoy:v1.36.7
> docker pull docker.m.daocloud.io/docker/desktop-containerd-registry-mirror:v0.0.4
> docker tag docker.m.daocloud.io/docker/desktop-containerd-registry-mirror:v0.0.4 docker/desktop-containerd-registry-mirror:v0.0.4
> docker pull docker.m.daocloud.io/docker/desktop-cloud-provider-kind:v0.6.0
> docker tag docker.m.daocloud.io/docker/desktop-cloud-provider-kind:v0.6.0 docker/desktop-cloud-provider-kind:v0.6.0
> docker desktop kubernetes reset-cluster
> ```
>
> 镜像站地址按实际网络环境替换；不要把镜像站凭据写入仓库。
> `docker desktop kubernetes reset-cluster` 会重建 Kubernetes 集群并清空 K8s 内数据，仅用于首次启用或故障恢复；不要在有 K8s 演示数据时执行。

## 3. 配置与密钥

- 非敏感配置：`k8s/01-configmap.yaml`（连接地址、端口、JVM 参数、`EXPECTED_SCHEMA_VERSION`）。
- 敏感配置：`mallagent-secrets`，由 `scripts/create-k8s-secret.ps1` 从 `.env.k8s` 读取并在部署时创建。
- `.env.k8s` 已被 `.gitignore` 忽略；**禁止提交任何真实密码或 JWT 密钥**。
- `scripts/create-k8s-secret.ps1` 首次运行会生成随机值并写入 `.env.k8s`；后续复用，避免无意轮换 MySQL/Redis/RabbitMQ 密码。
- Secret 只注入需要的容器：`MYSQL_ROOT_PASSWORD` 只用于 MySQL；业务容器只拿应用密码和 JWT/管理员等凭据。
- 初始管理员密码由脚本生成，保存在被 gitignore 的 `.env.k8s` 的 `K8S_ADMIN_INIT_PASSWORD`；不要提交或打印。
- **不要单独删除 K8s Secret 而保留 MySQL/RabbitMQ PVC**：MySQL/RabbitMQ 只在首次初始化时读取密码，PVC 已存在时不会随 Secret 更新；否则应用将无法连接。必须同时重建 PVC 或手动修改数据库用户密码。
- K8s 默认关闭 Swagger：`SPRINGDOC_API_DOCS_ENABLED=false`、`SPRINGDOC_SWAGGER_UI_ENABLED=false`。

## 4. 一键部署

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\deploy-k8s.ps1
```

脚本步骤：

1. 构建带唯一标签的后端/前端镜像。
2. 创建/更新 Namespace 和 Secret。
3. 应用 ConfigMap，并从 `src/main/resources/db/migration/V*__*.sql` 推导 `EXPECTED_SCHEMA_VERSION`。
4. 部署 MySQL/Redis/RabbitMQ，等待 Pod Ready。
5. 删除并重建 Flyway Job，等待成功；失败时输出 Job 日志并停止。
6. 部署单副本 `mallagent-backend-bootstrap`（`ADMIN_INIT_ENABLED=true`）创建初始管理员，确认后删除。
7. 部署 `mallagent-backend` 双副本（`ADMIN_INIT_ENABLED=false`）并等待滚动完成。
8. 部署前端双副本、NodePort 30088、PDB。
9. 导入演示商品数据（可加 `-SkipDemoData` 跳过）。

可选参数：

```powershell
# 只使用已构建的镜像
.\scripts\deploy-k8s.ps1 -SkipBuild -ImageTag phase3-20261114150000

# 跳过演示数据
.\scripts\deploy-k8s.ps1 -SkipDemoData

# 跳过管理员引导（仅当数据库中 admin 已存在）
.\scripts\deploy-k8s.ps1 -SkipBootstrap
```

## 5. 访问地址

```text
商城前端：            http://localhost:30088（NodePort；Docker Desktop 默认不映射到宿主）
  Docker Desktop 请改用：kubectl port-forward -n mallagent svc/frontend 30088:80
后端健康检查（需端口转发）：
  kubectl port-forward -n mallagent svc/backend 18080:8080
  curl http://127.0.0.1:18080/api/v1/system/health
管理端口（仅调试/指标）：
  kubectl port-forward -n mallagent svc/backend-management 18081:8081
  curl http://127.0.0.1:18081/actuator/health/readiness
```

管理端口没有 NodePort/LoadBalancer，不通过前端 Nginx 暴露。

## 6. Flyway Job 与 schema 门禁

- 后端 Deployment 设置 `SPRING_FLYWAY_ENABLED=false`，启动阶段不执行迁移。
- Job 使用同一后端镜像，通过 Spring Boot 的 `PropertiesLauncher` 启动独立的 `FlywayMigrationApplication`；该入口不创建 Spring 上下文，只连接 MySQL 执行 Flyway，然后退出。这样不会加载 Web/Security/Redis/RabbitMQ，避免无 Web 环境下 Security 自动配置失败。
Job 只注入 `MYSQL_HOST/MYSQL_PORT/MYSQL_DATABASE/MYSQL_USER/MYSQL_PASSWORD` 和 `JAVA_OPTS`，不需要 JWT、Redis、RabbitMQ。

- 后端 `wait-for-schema` initContainer 等待 MySQL，并检查：

```sql
SELECT version FROM flyway_schema_history
WHERE success = 1 ORDER BY installed_rank DESC LIMIT 1;
```

- 只有返回值等于 `EXPECTED_SCHEMA_VERSION` 才允许业务容器启动。
- 迁移失败时 Job 非 0 退出；后端 Pod 停留在 Init，不接收流量。

## 7. 探针与优雅停机

```text
startupProbe   GET /actuator/health/liveness   :8081  period 5s, failureThreshold 36
livenessProbe  GET /actuator/health/liveness   :8081  period 10s, failureThreshold 3
readinessProbe GET /actuator/health/readiness  :8081  period 5s, failureThreshold 3
```

- liveness 不含 MySQL/Redis/RabbitMQ；依赖故障不会导致重启。
- readiness 含 MySQL/Redis；RabbitMQ 不是就绪必需依赖。
- `terminationGracePeriodSeconds: 45`，`preStop sleep 5`；Spring Boot 单阶段停机等待 30s。
- 停机期间 readiness 返回 `503 OUT_OF_SERVICE`，在途请求完成后进程退出。

## 8. 双副本注意事项

- JWT 使用同一个 Secret；Access Token 无状态。
- Refresh Token 使用 Redis `GETDEL` 原子轮换，并发/多实例下只能成功一次。
- 商品缓存、登录失败计数、Token 黑名单均在共享 Redis 中，无本地缓存。
- 订单超时扫描在两个 Pod 都运行；通过订单行锁和状态条件更新保证同一订单只取消一次，库存流水唯一约束保证不重复回补。
- 初始管理员使用单副本 bootstrap 创建，避免双副本初始化竞态；稳定运行的副本设置 `ADMIN_INIT_ENABLED=false`。
- MySQL/Redis/RabbitMQ 均为单副本，是演示环境的单点；后端双副本不等于依赖高可用。

## 9. 验证命令

```powershell
kubectl get pods -n mallagent -o wide
kubectl get endpoints backend -n mallagent
kubectl get svc -n mallagent
kubectl get pvc -n mallagent
kubectl get pdb -n mallagent

# 探针（对任一后端 Pod）
kubectl exec -n mallagent <backend-pod> -- curl -s http://127.0.0.1:8081/actuator/health/readiness

# Flyway 历史
kubectl exec -n mallagent mysql-0 -- env MYSQL_PWD=<password> mysql -N -s -umallagent mallagent -e "SELECT COUNT(*) FROM flyway_schema_history WHERE success=1;"

# 故障模拟（保留 PVC）
kubectl scale statefulset mysql -n mallagent --replicas=0
kubectl scale statefulset mysql -n mallagent --replicas=1
```

完整的故障、滚动更新、Pod 失败、持久化和多副本验收清单见 `docs/test-plan.md` 的 Kubernetes 部分（实施阶段补充）。

## 10. 清理

**不要**直接执行 `kubectl delete -f k8s/`，因为它包含 `00-namespace.yaml`，删除 namespace 会连带删除 PVC 和 K8s 演示数据。

安全清理工作负载（保留 PVC、Secret、Namespace）：

```powershell
kubectl delete -f k8s/20-flyway-job.yaml -f k8s/21-backend.yaml `
  -f k8s/22-frontend.yaml -f k8s/23-backend-bootstrap.yaml -f k8s/30-pdb.yaml `
  --ignore-not-found

kubectl delete -f k8s/10-mysql.yaml -f k8s/11-redis.yaml -f k8s/12-rabbitmq.yaml `
  --ignore-not-found

# StatefulSet 配置了 persistentVolumeClaimRetentionPolicy: Retain，PVC 保留
kubectl get pvc -n mallagent
```

只有在明确要丢弃 K8s 演示数据时，才删除 namespace：

```powershell
# 危险：删除 namespace 会删除其中的 PVC 和 K8s 演示数据
# kubectl delete namespace mallagent
```

不要执行 `docker compose down -v`。K8s 与 Compose 可以共存，但 Docker Desktop 约 8GB 内存，K8s 测试期间建议 `docker compose stop`（不加 `-v`）。

## 11. 已知限制

- Docker Desktop 单节点，只能验证 Pod 级高可用，不能验证节点故障。
- MySQL/Redis/RabbitMQ 单副本，无数据库/缓存/消息中间件 HA。
- 未部署 Prometheus/Grafana、Ingress、Helm、Service Mesh、CI/CD。
- 前端镜像以默认 Nginx 用户运行；生产可进一步改为非 root 镜像。
- K8s Secret 在本地集群中只做 base64 编码；生产应使用外部 Secret Manager 和严格 RBAC。
