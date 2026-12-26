# GoldenDB Oracle 实例配置

从自建入口选择 GoldenDB Oracle ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-goldendboracle` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口 `5502`、`GoldenDB Oracle JDBC Driver / 5.1.46.77` 与 SSH 面板（不显示 SSL）。
- 扩展复测。核对 Oracle SQL Engine、可切换 database 过滤、表/视图/物化视图/序列元信息、数据类型、DML/事务与不支持能力边界。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `GoldenDBOracle`，选中“GoldenDB Oracle”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `GoldenDBOracle` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `GoldenDBOracle` 的真实测试端点和匹配驱动（官方 `ZXCLOUD-GoldenDB-Java-Connector`）。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-goldendboracle`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=GoldenDBOracle&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-goldendboracle-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-goldendboracle`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（驱动、模式校验与 SSL/中断边界）。** 表单仅提供 `GoldenDB Oracle JDBC Driver / 5.1.46.77`（缺 JAR 时不跨模式回退）；用 `GoldenDB MySQL` 连接同一 Oracle 兼容实例须返回兼容模式不匹配；“SSH/SSL”仅提供 SSH、不显示 SSL（Oracle 驱动属性固定 `useSSL=false/requireSSL=false`）；查询页签不显示“中断”按钮。共享图标对齐、并发与制品检查见[GoldenDB MySQL 实例配置](ds-goldendbmysql.md)。
- **扩展回归（SQL Engine、对象树与元信息）。** SQL Engine 为 `Oracle SQL`，执行 `SELECT 1 FROM DUAL`、`SYS_CONTEXT`、`USERENV` 与 Oracle 表达式。数据源树不展示无法 `setCatalog()` 的 `information_schema`、`performance_schema`，`_gdb_sysdb`、`sys` 和业务库均可打开且无 `listLeaf` 错误；业务库仅展示表、视图、物化视图和序列并可逐项刷新（表/视图走 `INFORMATION_SCHEMA`，序列/物化视图走 GoldenDB systb/DBA 视图，不依赖不存在的 `ALL_TAB_COMMENTS`/`SYS.ALL_MVIEWS`）。表详情中列、主键与 `PRIMARY/MULTIPLE` 索引不触发 Oracle enum NPE，全局索引物理表不入树；创建物化视图后刷新，`*_gdb_tmp_mview` 内部表与物化视图仅出现在物化视图分类、不泄漏到普通表，且可通过 `_GDB_SYSDB.DBA_MVIEWS` 回读。
- **扩展回归（数据类型、DML 与事务）。** 查询 `NUMBER`、`VARCHAR2`、`DATE`、`TIMESTAMP`、`CLOB`、`BLOB` 不出现 `Unsupported decimal/varchar type`；验证隔离对象 INSERT/UPDATE/DELETE 与 commit/rollback，测试后回滚并清理 `codex_gdb_oracle_*` 对象。

## Gotchas

- 使用已有可写测试库。部分实例允许建库但禁用删库（HY000 8171），无需为此流程另建数据库。
- Procedure/Function/Trigger、Package、带变量/循环/条件的匿名块与 Scheduler Job 当前会被 Oracle SQL Engine 报“语句无法解析”，须按控制台实际结果记录，不得用直连 JDBC 探针替代。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 GoldenDB Oracle 隔离实例。
