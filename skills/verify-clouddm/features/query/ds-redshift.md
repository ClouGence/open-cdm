# Redshift 实例配置

从亚马逊云入口选择 Redshift ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-redshift` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 扩展复测。从亚马逊云入口配置测试集群，检查数据库、schema、分布表字段和已知查询结果。

## How to get to it (user POV)

进入“实例 → 新增”，选择“亚马逊云”，搜索 `Redshift`，选中对应产品并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `Redshift` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `Redshift` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-redshift`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=Redshift&deployType=AWS_CLOUD_HOSTED`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-redshift-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-redshift`，逐步回读新增、修改、删除和审批执行后的结果。

## Gotchas

若本轮构建未启用 Redshift 插件，必须记录阻塞。不能使用其他兼容 PostgreSQL 协议的实例替代。

当前版本在 `backend/settings.gradle` 中注释了 `ds-redshift`，标准构建的亚马逊云分类中搜不到该卡片，记录 BLOCKED。仅在支持该插件的测试构建上复测后续表单。普通连接检查不保存外部连接。扩展复测需另备获授权的 Redshift 隔离实例。
