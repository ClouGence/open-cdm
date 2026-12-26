# KingbaseES Oracle 实例配置

从自建入口选择 KingbaseES Oracle ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-kingbaseesoracle` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口 `54321`、驱动族 `KingbaseES JDBC Driver` 与版本 `9.0.1`。
- 扩展复测。进入 Oracle 兼容模式库验证内部 schema 过滤、索引表达式解析、Oracle SQL Engine 查询及通用四模式闭环。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `KingbaseESOracle`，选中“KingbaseES Oracle”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `KingbaseESOracle` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `KingbaseESOracle` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-kingbaseesoracle`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=KingbaseESOracle&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-kingbaseesoracle-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-kingbaseesoracle`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（Oracle 兼容模式专项）。**
  - 对象树直接展开到 Schema：隐藏 `information_schema`、`pg_catalog` 及 KingbaseES 内部 schema，保留业务 `public`；右键刷新移除旧系统 schema 且无重复节点或 Console 错误。
  - 展开 `meta_child` 及 `public` 全部可见表、视图、函数、过程、触发器，真实展开索引详情回归 `pg_get_indexdef` 表达式解析：不得出现 `trim set should have only one character` 或 `Unsupported varchar2/nvarchar/number/numeric type`。
  - SQL Engine 专项：执行 `NVL`、`DUAL`、sequence、`MERGE`、`SYSDATE`、`TO_CHAR` 验证原生 Oracle SQL Engine 解析与执行；中断恢复使用 `SELECT pg_sleep(30) FROM DUAL`，取消并回滚后同页签连接不永久关闭。
  - 其余四模式共享回归见[KingbaseES PostgreSQL 实例配置](ds-kingbaseespostgresql.md)。

## Gotchas

- 用 `SHOW database_mode` 核对实际兼容模式，按结果选择产品。仅连接到同一品牌的其他模式不能判通过。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 KingbaseES Oracle 隔离实例。
