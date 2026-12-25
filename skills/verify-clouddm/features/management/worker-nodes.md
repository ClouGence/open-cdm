# 工作集群与机器列表

管理员选择集群后查看 Sidecar 机器及其生命周期和资源情况。

## Sub-features

- `worker-nodes-1` 查看工作集群
- `worker-nodes-2` 按集群进入机器列表
- `worker-nodes-3` 资源监控、配置、启停和升级

## How to get to it (user POV)

数据访问 → 部署管理 → 工作集群 `/#/data-access/deployment/worker` → 机器列表 `/#/data-access/deployment/worker/:clusterId`。另核对 `/#/data-access/cluster` 及旧详情入口 `/#/data-access/cluster/list/:clusterId`、`/#/dmmachine/list/:clusterId`、`/#/system/dmmachine/list/:clusterId`。

## Driving it with Playwright

Preconditions: 至少一个有机器的集群，具备部署读取权限。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" worker-nodes`。切换工作集群，点击“机器列表”，检查地址包含集群 ID，查询后确认有操作列并对照 `clusters` 和 `instances`。
- **集群分组与空态重定向。** 分别进入含 Sidecar 的集群和空集群，核对数据展示与空态；直接访问旧路径 `/#/data-access/cluster/list/<clusterId>` 重定向到同一 `/#/data-access/deployment/worker/<clusterId>` 页面，返回后可继续切换三个部署页签（页签顺序与控制集群见[控制集群](console-nodes.md)）。
- **资源监控与行操作。**
  - 打开“资源监控”核对机器 ID、负载、CPU 使用率、JVM 内存使用率、已使用和最大会话数：零值须正常展示（非空白），刷新后仍为同一台机器，主列表不再展示这五列。
  - 操作列直接显示“插件管理”（点击直接打开“插件管理 · 节点名称”弹窗，无下拉菜单；Sidecar 插件分发与重启一致性见[商业插件管理](commercial-plugins.md)）；“重启”仅位于“更多”菜单中，“更多”按顺序展示启动、停止、重启、删除，核对禁用态及重启、删除的二次确认。
- **权限与视口。** 仅含 `DM_WORKER_READ` 的只读账号工作实例页无“添加机器”与“更多”入口，可查看“资源监控”与只读“插件管理”；无 `DM_WORKER_READ` 账号隐藏入口且直达主路由与旧机器列表路由均离开目标页。在 `1440×900`、`1024×768`、`390×844` 及暗色主题下无双滚动条或操作列遮挡，宽表仅在内容区横向滚动。

## Gotchas

- Alone 内置 Worker 无法证明远端 Sidecar 生命周期；旧详情链接应指向同一集群。
- 仅在专用测试集群与 Sidecar 节点执行增删、启停、重启与卸载验证。
