# Etcd 实例配置

从自建入口选择 Etcd ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-etcd` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。确认地址是单独的连接字段，按插件要求校验端点格式。驱动选项应与该产品后端返回的默认驱动家族和版本一致。
- 扩展复测。核对 `DsClassify=CACHE` 分类元数据，双击普通键与带空格键生成 `get` 快捷查询并正确读取目标值。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `Etcd`，选中“Etcd”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `Etcd` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `Etcd` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-etcd`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=Etcd&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-etcd-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-etcd`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（分类与键快捷查询）。** 在隔离 Etcd 准备普通唯一前缀键和带空格键及已知值；在 `/#/sql` 打开 Etcd 并分别双击两个键，核对生成的 `get` 命令已替换为实际键名（无残留 `%%KEY%%`）、带空格键保留完整引用、只返回目标键值且无 Schema 属性缺失异常；刷新后重试一致。数据源分类契约与关系型对照见[对象树与元数据](sql-objects.md)；查询页签不显示会话“只读”切换按钮（见[OpenSearch 实例配置](ds-opensearch.md)）。

## Gotchas

- Etcd 分类保持 `CACHE`，类型选择器的“缓存”Tab 应包含 Etcd。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 Etcd 隔离实例。
