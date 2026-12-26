# OceanBase Oracle 实例配置

从自建入口选择 OceanBase Oracle ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-obfororacle` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口为 `1521`。驱动选项应与该产品后端返回的默认驱动家族和版本一致。
- 扩展复测。使用 Oracle 租户检查属主列表和视图详情，核对不同租户间的对象不可混用。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `ObForOracle`，选中“OceanBase Oracle”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `ObForOracle` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `ObForOracle` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-obfororacle`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=ObForOracle&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-obfororacle-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-obfororacle`，逐步回读新增、修改、删除和审批执行后的结果。

## Gotchas

产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 OceanBase Oracle 隔离实例。
