# 控制集群

管理员检索 Console，核对通信地址、状态及实例操作。

## Sub-features

- `console-nodes-1` 默认部署页与控制节点
- `console-nodes-2` 实例筛选与空结果恢复
- `console-nodes-3` 节点插件和重启条件

## How to get to it (user POV)

数据访问 → 部署管理 `/#/data-access/deployment` 默认转到 `/#/data-access/deployment/control`。旧入口 `/#/dmmachine`、`/#/system/dmmachine` 默认也进入控制集群。

## Driving it with Playwright

Preconditions: 当前管理员可读部署信息，初始化时注册了本轮 `console-` 节点。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" console-nodes`。读取节点 ID，输入不存在的关键词并回车，确认节点消失。输入完整 ID 后回车，核对 `console`、`no-match` 和 `match` 中的同一实例。
- **默认重定向与页签顺序。** 从“数据访问 → 部署管理”进入默认重定向至 `/#/data-access/deployment/control`，页签顺序依次为“控制集群”、“工作集群”、“商业插件”；控制节点表包含 Console 实例 ID、通信地址、状态及“插件管理 / 重启”操作。快速连续切换三个页签，最终表格与最后选中页签一致，刷新保留当前页签。
- **加载态与离线租约恢复。** 首次加载及点击“查询”期间，查询按钮禁用、无加载图标且加载前后宽度一致，表格显示加载状态，结束后恢复可点。多节点隔离环境中仅停止专用 Console 并等待租约过期，点击“查询”确认该实例变为“离线”而其余节点正常；恢复后同一实例 ID 回到“就绪”。
- **节点插件、权限与视口。** 打开控制节点“插件管理”核对弹窗标题“插件管理 · 节点名称”及目标/已加载版本（完整插件生命周期见[商业插件管理](commercial-plugins.md)，工作节点对照见[工作集群与机器列表](worker-nodes.md)）。仅含 `DM_WORKER_READ` 时隐藏“重启”操作并保留只读“插件管理”；无 `DM_WORKER_READ` 时隐藏入口且直达主路由/旧路由离开目标页。在 `1440×900`、`1024×768`、`390×844` 及暗色主题下无双滚动条或按钮遮挡。

## Gotchas

- 脚本不会重启服务；升级同一管理库前须先停止所有旧版 Console 再迁移启动。
- 离线、只读节点与无权限账号须单独核对操作限制。
