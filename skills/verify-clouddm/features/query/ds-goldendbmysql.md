# GoldenDB MySQL 实例配置

从自建入口选择 GoldenDB MySQL ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-goldendbmysql` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口 `5502`、`GoldenDB MySQL JDBC Driver / 5.1.46.86` 及 SSH 面板（不显示 SSL）。
- 扩展复测。核对双模式独立图标对齐、MySQL 8 SQL Engine、可切换 database 过滤、单层分发表 DDL 与 `SHOW DISTRIBUTION`、DML/只读 `READ COMMITTED` 事务、普通 `EXPLAIN` 与并发生命周期。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `GoldenDBMySQL`，选中“GoldenDB MySQL”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `GoldenDBMySQL` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `GoldenDBMySQL` 的真实测试端点和匹配驱动（官方 `ZXCLOUD-GoldenDB-Java-Connector`）。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-goldendbmysql`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=GoldenDBMySQL&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-goldendbmysql-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-goldendbmysql`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（类型、图标、驱动与连接）。** 主数据库分组中相邻显示 GoldenDB MySQL 与 GoldenDB Oracle（均为蓝橙字标），列表在统一 48px 图标槽内居中且名称左对齐；MySQL 仅提供 `GoldenDB MySQL JDBC Driver / 5.1.46.86`（缺 JAR 时明确不可用，不得跨模式或静默回退 MySQL Connector/J）；端口默认 `5502` 可编辑；连接 Oracle 兼容实例须提示仅支持 MySQL 兼容模式；“SSH/SSL”仅提供 SSH、不显示 SSL（MySQL 驱动属性固定 `sslMode=DISABLED`）。失败信息区分认证/网络/驱动且不泄露密码。
- **扩展回归（元信息与对象树）。** 展开数据源树验证 `_gdb_audit`、`dbagent`、`information_schema`、`performance_schema`、`recyclebin` 不展示；`_gdb_query_rewrite`、`_gdb_sysdb`、`heartbeat_info`、`mysql`、`sys` 和业务库均可打开且无 `listLeaf`/`Unknown database` 错误；业务库仅展示表和视图（不展示 Procedure/Function/Trigger）；核对列、默认值、精度、PK、复合 UK、普通索引、外键，以及 HASH/RANGE/LIST/DUPLICATE 表分发属性与服务端 `SHOW DISTRIBUTION FROM <table>` 的 `Dist_type/Dist_key/Groups` 一致（不混用 partition 与 distribution）；最小权限账号下单项无权仅局部降级不拖垮整棵树。
- **扩展回归（SQL Engine、DML、事务、DDL 与 Explain）。** SQL Engine 仅为 `MySQL`（无 `GoldenDB SQL`）；验证反引号、CTE、`IFNULL`、`LIMIT`、窗口函数及多表 UPDATE/DELETE 分析（RHV6.1.03.12SP5 上 `ON DUPLICATE KEY UPDATE` 返回 `must be 'SW'` 记为 `UNSUPPORTED`）。隔离表验证唯一行 INSERT/UPDATE/DELETE、DECIMAL/DATETIME/BLOB/VARBINARY/JSON/NULL、空/单条/跨页/大结果集分页。手动事务仅显示并使用 `READ COMMITTED`，验证回滚/提交并恢复自动事务。CN 租户用表结构编辑器建 HASH/RANGE/LIST/DUPLICATE 单层分发表、增删普通索引、ADD/DROP COLUMN 无幽灵列（多级 CASE 仅只读回显）。验证“执行计划”对常量与只读表生成普通 `EXPLAIN`（含 CN SQLNode 与 DN 计划行），且页签不显示“中断”按钮。
- **扩展回归（并发、重连与制品）。** 快速连点两次“测试”/“执行”由 loading 防重；两标签页并行 SELECT 不串页签；重启 CN 或服务后刷新重开恢复可用；核对运行目录 `ds-goldendb-lib.jar` 与构建一致且发布包不含未授权厂商 JAR。Oracle 兼容模式扩展复测见[GoldenDB Oracle 实例配置](ds-goldendboracle.md)。

## Gotchas

- GoldenDB Lite 单 DN 仅作标准 JDBC/元信息/DML/事务补充回归，不能替代 CN 分布式 DDL 与活动 CN 重连验收。
- 未完成元信息、DML、事务和 DDL 验证前，不能仅凭连接测试成功标为全部通过。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 GoldenDB MySQL 隔离实例。
