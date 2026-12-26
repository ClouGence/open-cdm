# SQL Server 实例配置

从自建入口选择 SQL Server ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-sqlserver` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口为 `1433`。驱动选项应与该产品后端返回的默认驱动家族和版本一致。
- 扩展复测。在查询工作台验证 `FROM` 表名补全、`WHERE`/别名/`SELECT` 字段前缀补全、常量视图字段补全回退与重开一致性。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `SQLServer`，选中“SQL SERVER”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `SQLServer` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `SQLServer` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-sqlserver`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=SQLServer&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-sqlserver-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-sqlserver`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（表、字段与视图补全）。** 先通过只读 `SERVERPROPERTY('ProductVersion')` / `SERVERPROPERTY('Edition')` 记录真实数据库版本，并用 `INFORMATION_SCHEMA.COLUMNS` 核对测试表字段（含标识列及同前缀字段如 `Id`、`Col1`/`Col2`/`Col3`），不执行不完整 SQL：
  - **表名补全：** 输入 `SELECT * FROM <表名前缀>`（自动或 `Ctrl+Space` 触发），候选出现真实测试表并标为“表”（不可仅凭关键字判通过）。
  - **普通字段、别名与 SELECT 列表：** 分别在 `SELECT * FROM dbo.<table> WHERE <前缀>`、`SELECT * FROM dbo.<table> AS d WHERE d.<前缀>`、`SELECT <前缀> FROM dbo.<table>` 及标识列单字母前缀处触发补全：列出真实字段，接受后插入正确字段名或别名限定名；空前缀位置仍按现有策略优先提示 `*`。若仅见 `coalesce/collate/column` 等关键字，须查后台日志是否抛出 `AbstractRdbUmiService.fetchSelectObject` 的 `UnsupportedOperationException`（勿误判为权限不足）。
  - **视图字段补全：** 隔离库创建唯一常量视图 `CREATE VIEW dbo.[codex_issue225_v_<suffix>] AS SELECT CAST(1 AS int) AS view_id, CAST(N'probe' AS nvarchar(20)) AS view_note;`，输入 `WHERE view_` 触发补全应出现标记为列的 `view_id`/`view_note` 且无 `UnsupportedOperationException`；测完立即 `DROP VIEW`。
  - **生命周期：** 收起并重复触发，关闭清空后的测试窗口并从同一 Schema 重开复测，结果一致且不混入他页字段。

## Gotchas

- 以服务端 `SERVERPROPERTY` 为准记录覆盖版本，单个版本不能代表 SQL Server 2012 等其他版本。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 SQL Server 隔离实例。
