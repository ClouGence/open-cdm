# KingbaseES PostgreSQL 实例配置

从自建入口选择 KingbaseES PostgreSQL ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-kingbaseespostgresql` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口 `54321`、驱动族 `KingbaseES JDBC Driver` 与版本 `9.0.1`。
- 扩展复测。作为 KingbaseES 四兼容模式共享基线，验证独立入口、模式不匹配拦截、`categories.levels` 层级契约、对象树与索引详情、模式 SQL Engine、DML/手动事务/DDL/Explain、中断与重启恢复、最终制品与单产品 CloudDM 边界。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `KingbaseESPostgreSQL`，选中“KingbaseES PostgreSQL”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `KingbaseESPostgreSQL` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `KingbaseESPostgreSQL` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-kingbaseespostgresql`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=KingbaseESPostgreSQL&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-kingbaseespostgresql-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-kingbaseespostgresql`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（四模式入口、模式匹配与层级契约）。**
  - 新增弹窗独立展示 KingbaseES PostgreSQL/MySQL/Oracle/SQLServer 四卡片（不合并为混合模式），默认端口均 `54321`、`KingbaseES JDBC Driver / 9.0.1`。填写隔离 Catalog `test`、Schema `public` 测试保存；错密码/端口报错明确；指向另一兼容模式端口时显示 `expected/actual` 模式不匹配且不自动回退。
  - `/api/entry/dmConsoleSettings` 的 `data.dsSettingDef[dsType].categories.levels` 为工单、安全规则范围与对象树层级的唯一来源：Catalog+Schema 类型资源 key 同时含 catalog 与 schema，仅 Schema 类型不补空 catalog，页面不硬编码 `CATALOG_SCHEMA_TYPES`/`hasSchema`。
- **扩展回归（对象树、PG 专项 SQL 与四模式快切）。**
  - PG 模式展开 Catalog `test` → Schema `public`，隐藏 `kingbase`/`security`/`template0`/`template1` 系统 Catalog，右键刷新移除旧系统 schema 且不重复追加；展开 `meta_child` 核对 5 列、PK、复合 UK、普通复合索引和外键，展开索引详情回归 `pg_get_indexdef` 无 `trim set should have only one character`，并遍历 `public` 全部表、视图、函数、过程、触发器。
  - 快速连续切换 MySQL → Oracle → PostgreSQL → SQLServer 表/视图详情，异步结束后 Console error 为 0，无 `columnList` 写旧节点或跨模式串 tab。
  - PG SQL Engine 执行 CTE、`RETURNING`、`ON CONFLICT`、dollar quote，确认解析/切分/安全分析/执行全链路走原生 PostgreSQL SQL Engine（非 `sql-kingbasees`）。
- **扩展回归（DML、手动事务、DDL/Explain、中断与恢复）。**
  - `meta_child` 验证 INSERT/UPDATE/DELETE 各影响 1 行并回读终态；手动事务 UI 切手动、记录隔离级别、UPDATE 后点“回滚”回读不变（不得以自动事务 `BEGIN/ROLLBACK` 替代），结束恢复自动事务；ADD/DROP COLUMN `note` 提交后刷新无幽灵列，“执行计划”返回 `QUERY PLAN`。
  - 执行 `SELECT pg_sleep(30)` 点“中断”确认取消：执行信息显示“正在执行的查询被取消”及服务端 cancel 错误，回滚后同页签 recovery SELECT 成功（不永久关闭连接）。重启后端或单模式容器后旧请求结束 loading、显式重连恢复且不影响其他三模式。
- **扩展回归（制品、公共模块与单产品边界）。**
  - 核对源码 fat JAR、运行目录和发行包内 `ds-kingbasees-lib.jar` SHA-256 一致，在最终运行时复验四模式 `meta_child` 与专项 SELECT；改动 `dsc-common-*` 时同步在可连接的原生库（如原生 PostgreSQL）做表详情回归。
  - 验证 `/#/datasource`、`/#/data-access/cluster`、`/#/system/permission`、`/#/sql` 仅请求 `/api/entry/**`（无 `/cloudcanal/**`、CloudCanal 切换/DataJob 入口），访问已移除的 `/system/data_rules`、`/system/desensitization`、`/system/data_code` 不加载旧页面或请求旧接口，Console error 为 0。
  - 其余三模式专项差异见[KingbaseES MySQL](ds-kingbaseesmysql.md)、[KingbaseES Oracle](ds-kingbaseesoracle.md)、[KingbaseES SQLServer](ds-kingbaseessqlserver.md)。

## Gotchas

- 用 `SHOW database_mode` 核对实际兼容模式，按结果选择产品。仅连接到同一品牌的其他模式不能判通过。
- 未完成对象树、DML、事务、DDL 与中断恢复前，不能仅凭连接成功标为模式通过。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 KingbaseES PostgreSQL 隔离实例。
