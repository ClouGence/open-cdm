# KingbaseES SQLServer 实例配置

从自建入口选择 KingbaseES SQLServer ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-kingbaseessqlserver` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口 `54321`、驱动族 `KingbaseES JDBC Driver` 与版本 `9.0.1`。
- 扩展复测。在 SQL Server 兼容模式库验证 Catalog/Schema 过滤、版本与视图元信息、T-SQL 方言查询及通用四模式闭环。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `KingbaseESSQLServer`，选中“KingbaseES SQLServer”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `KingbaseESSQLServer` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `KingbaseESSQLServer` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-kingbaseessqlserver`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=KingbaseESSQLServer&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-kingbaseessqlserver-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-kingbaseessqlserver`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（SQLServer 兼容模式专项）。**
  - 对象树展开 Catalog `test` 后展开 Schema：隐藏系统 Catalog（`kingbase`/`security`/`template0`/`template1`）及内部 schema（`pg_catalog`/`pg_toast`/`pg_temp_*`/`sys_catalog`），保留 `dbo` 与业务 `public`；右键刷新移除旧系统 schema 且无重复节点或 Console 错误。
  - 核对 `KingbaseES V009R001C010` 由 `KingbaseESSQLServerMainVersion` 处理，表详情完整加载列、PK、复合 UK、普通索引与外键，打开“视图”分类逐个展开业务视图，遍历全部表/视图/函数/过程/触发器：不得出现 `Unsupported SqlServer version KingbaseES`、`DBCC USEROPTIONS` 或缺少 `sys.default_constraints`/`sys.all_views` 错误。
  - SQL Engine 专项：执行方括号、`TOP`、`ISNULL`、`IDENTITY`、`NVARCHAR` 验证原生 SQLServer SQL Engine 解析与执行。
  - 其余四模式共享回归见[KingbaseES PostgreSQL 实例配置](ds-kingbaseespostgresql.md)。

## Gotchas

- 用 `SHOW database_mode` 核对实际兼容模式，按结果选择产品。仅连接到同一品牌的其他模式不能判通过。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 KingbaseES SQLServer 隔离实例。
