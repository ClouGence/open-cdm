# 商业插件管理

管理员按名称检查插件、版本及各 Console 和 Sidecar 的生效情况。

## Sub-features

- `commercial-plugins-1` 列表过滤与历史入口
- `commercial-plugins-2` 上传候选包、节点分配、同步与重启
- `commercial-plugins-3` 版本启停和卸载

## How to get to it (user POV)

数据访问 → 部署管理 → 商业插件 `/#/data-access/deployment/plugins`。旧链接 `/#/dmmachine?tab=plugins`、`/#/system/dmmachine?tab=plugins`、`/#/data-access/cluster?tab=plugins`。

## Driving it with Playwright

Preconditions: 部署管理可读，不要求已安装商业插件。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" commercial-plugins`。查看目录，查询不存在的名称确认无插件行，清空后切回控制集群。打开首个旧链接并核对 `legacy` 路由和搜索控件。
- **上传校验边界。** 在“上传插件”弹窗测试非 `.jar`、空文件、损坏 JAR、缺少 `CloudDM-SDK-Version` 的 JAR，均须明确拒绝且列表不变；重复上传相同 JAR 幂等不增重，上传相同声明版本但内容不同的 JAR 被拒绝。
- **版本管理与多节点重启一致。**
  - 上传匹配宿主 SDK 的 v1/v2 后，打开标题为“版本管理”的弹窗（直接展示版本表，无单独操作列），初始启用开关均关闭、列表“启用版本”与节点“目标版本”均为空。
  - 开启 v1 开关后两台在线 Console 的“目标版本”同步为 v1，重启两节点后“已加载版本”均为 v1。
  - 开启 v2 开关时 v1 开关自动关闭、两节点“目标版本”变为 v2 但仍运行 v1；仅重启节点 A 后详情同时含 v1/v2 且生效计数 `1/2`，再重启节点 B 后仅含 v2 且为 `2/2`；离线节点恢复后自动加载新启用版本。
  - 启用 SDK 不兼容版本时，不兼容节点立即显示“版本不兼容”且保留原运行版本，切回兼容版本刷新后恢复“待重启生效”/“已生效”。
  - 关闭插件总开关保留版本表选中标记、重启后卸载，重开总开关并重启恢复启用版本；关闭当前版本后重启卸载；卸载弹窗须显示正确插件名。
- **Sidecar 与双端插件。** Sidecar 插件点击生效节点数仅列工作节点；节点详情弹窗标题统一为“插件管理 · 节点名称”，Console 与 Sidecar 列一致、无操作列、无手动同步按钮或已同步版本列；在线节点含多个待重启插件时管理员底部仅展示一个“重启节点”按钮（只读仅见刷新与关闭）。Sidecar 自动拉包后显示目标 v1、已加载空、“待重启生效”，重启后生效；升级/降级/禁用/卸载仅在重启后切换且不影响内置与手工插件；双端插件在 Console 与 Sidecar 各自独立显示状态，Alone 模式提示重启整个应用并一次加载两端生效；离线节点不接收管理指令。
- **权限与视口。** 仅含 `DM_WORKER_READ` 的只读账号可打开只读“版本管理”与“插件管理”，隐藏“上传插件”、版本启停开关和“卸载”，启用状态为纯文本，直接请求 `/api/entry/commercialPlugin/{upload,setActiveVersion,updateEnabled,delete,restartNode,restartWorker}` 返回 `406`。在 `1440×900`、`1024×768`、`390×844` 及暗色主题下表格仅内容区横向滚动、弹窗操作无遮挡。控制与工作集群联动另见[控制集群](console-nodes.md)、[工作集群与机器列表](worker-nodes.md)。

## Gotchas

- 空目录只覆盖筛选和导航；须用节点详情及重启后的实际加载版本证明生效。
- 单 Console 环境跳过多节点隔离与离线追齐场景；测试后通过卸载与重启清理专用插件。
