# KingbaseES MySQL 实例配置

从自建入口选择 KingbaseES MySQL ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-kingbaseesmysql` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口 `54321`、驱动族 `KingbaseES JDBC Driver` 与版本 `9.0.1`。
- 扩展复测。进入 MySQL 兼容模式库验证内部 schema 过滤、物理类型矩阵、原生 MySQL SQL Engine 查询及通用四模式闭环。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `KingbaseESMySQL`，选中“KingbaseES MySQL”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `KingbaseESMySQL` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `KingbaseESMySQL` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-kingbaseesmysql`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=KingbaseESMySQL&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-kingbaseesmysql-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-kingbaseesmysql`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（MySQL 兼容模式专项）。**
  - 对象树直接展开到 Schema：隐藏 `information_schema`、`pg_catalog`、`pg_toast`、`pg_temp_*`、`pg_toast_temp_*`、`sys_catalog` 等内部 schema，保留业务 `public`；右键刷新后旧系统 schema 移除、不重复追加且 Console error 为 0。
  - 遍历 `public` 全部表、视图、函数、过程、触发器，以及含 `TINYINT`/`SMALLINT`/`INT`/`BIGINT`/`DECIMAL`/`NUMERIC`/`FLOAT`/`DOUBLE`/`BOOLEAN`/`BIT`/`CHAR`/`VARCHAR`/`TEXT`/`DATE`/`TIME`/`DATETIME`/`TIMESTAMP`/`BINARY`/`VARBINARY`/`BLOB`/`JSON` 的隔离类型矩阵表：服务端 `information_schema.columns.DATA_TYPE` 返回 `number`/`float4`/`double precision`/`boolean`/`bpchar`/`character_data`/`sql_identifier`/`cardinal_number`/`yes_or_no`/`oid` 时表详情完整加载、索引/唯一键/外键无缺失 `INFORMATION_SCHEMA.STATISTICS` 错误，不出现 `Unsupported KingbaseES MySQL physical type` 或 `AUTO_INCREMENT`/`DEFINER` 语法错误，DECIMAL/FLOAT/DOUBLE/BOOLEAN 非空值真实展示。
  - SQL Engine 专项：执行反引号、`IFNULL`、`LIMIT`、`ON DUPLICATE KEY UPDATE` 验证由 MySQL SQL Engine 解析、切分与执行（不使用 `sql-kingbasees`）。
  - 其余四模式共享回归（四卡片与默认驱动、模式不匹配拒绝、`categories.levels` 契约、`meta_child` 详情与四模式快切、DML/手动事务/DDL+Explain/中断 `pg_sleep(30)` 不断连/重启恢复/制品 SHA-256/单产品 CloudDM）见[KingbaseES PostgreSQL 实例配置](ds-kingbaseespostgresql.md)。

## Gotchas

- 用 `SHOW database_mode` 核对实际兼容模式，按结果选择产品。仅连接到同一品牌的其他模式不能判通过。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 KingbaseES MySQL 隔离实例。
