# CockroachDB 实例配置

从自建入口选择 CockroachDB ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-cockroachdb` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口 `26257`、默认库 `defaultdb`、PostgreSQL JDBC 驱动家族及 SSL 模式（`TRUST` / `CA` / `CLIENT_CERT`）。
- 扩展复测。覆盖独立 CockroachDB SQL 方言查询、`UPSERT`、`SHOW`、`AS OF SYSTEM TIME`、保存点与提交重试失败、DCL、语法组合、哈希/倒排/索引提示与限量 DML。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `CockroachDB`，选中“CockroachDB”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `CockroachDB` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `CockroachDB` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-cockroachdb`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=CockroachDB&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-cockroachdb-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-cockroachdb`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（新增默认值与主查询）。** 核对类型选择器中 CockroachDB 图标非空白占位，默认端口 `26257`、默认库 `defaultdb`、驱动家族 `PostgreSQL JDBC`、SSL 可选 `TRUST`/`CA`/`CLIENT_CERT`。进入工作台执行 `SELECT current_database(), current_schema(), version()` 核对真实版本（基准 24.3，PG 兼容 13）；在唯一隔离表（含 `INT PK`、`STRING`、`DECIMAL(12,2)`、`JSONB`）执行 `CREATE TABLE`、`UPSERT VALUES` 两次（更新原行并 `RETURNING`）、CTE/`ORDER BY`/`LIMIT`、`SHOW COLUMNS`/`SHOW CREATE TABLE`/`SHOW TABLES FROM db.schema` 及晚于建表时间的 `AS OF SYSTEM TIME` 查询，核对中文、单引号、小数与 JSON 值，且 `UPSERT` 不被当作只读、`SHOW` 不忽略对象权限。
- **扩展回归（事务、保存点与提交失败）。** Manual 模式下写 `id=101` → `SAVEPOINT user_checkpoint` → 写 `id=102` → 重复主键报错 → `ROLLBACK TO SAVEPOINT` → `RELEASE SAVEPOINT` → 提交，独立连接回读仅 `id=101` 存在（另分别核对首条 `SET TRANSACTION` 和 Auto 事务拦截）。在支持该变量的测试库设 `SET inject_retry_errors_on_commit_enabled=on`，写唯一行后提交：页面须明确显示 `restart transaction`、执行恢复可用、独立连接确认未提交，不得仅凭“递交事务”判通过；回滚并关开关后恢复 Auto。
- **扩展回归（DCL 与权限）。** 隔离库用唯一 `NOLOGIN` 角色验证 `CREATE ROLE IF NOT EXISTS ... WITH NOLOGIN`、`GRANT SELECT ON TABLE`、`GRANT SYSTEM VIEWACTIVITY`、schema 级 `GRANT USAGE`、成员与 `REVOKE ADMIN OPTION`、`ALTER DEFAULT PRIVILEGES ... GRANT SELECT ON TABLES` 继承验证，以及对应 `REVOKE`/`ALTER ROLE`/`CREATE|DROP USER`；执行 `REVOKE GRANT OPTION FOR USAGE ON ALL SEQUENCES IN SCHEMA public FROM <role>` 在 24.3 应解析拒绝（原生 SQLSTATE `42601`）且随后 `SELECT 1` 恢复。无管理权限账号执行同类 DCL 须被产品权限拦截。
- **扩展回归（语法组合、分页与索引/限量 DML）。** 隔离库建新库刷新后验证 `GROUP BY/HAVING/ORDER BY` 自动分页为 `ORDER BY ... LIMIT`（不得为 `LIMIT ... ORDER BY`）、CTE/window、`LIMIT 1 OFFSET 1`、原生错误恢复（视图改列类型、`ALTER PROCEDURE SECURITY`、重复主键）不冒充产品解析拒绝；验证哈希主键/索引、单多 `STORING`、JSON/数组倒排索引、`@primary`/具名索引/`FORCE_INDEX`/`NO_INDEX_JOIN`/方向选项与 `UPDATE/DELETE ... ORDER BY ... LIMIT ... RETURNING` 精确限量修改（`FORCE_INDEX` 与 `NO_INDEX_JOIN` 同时出现须报原生语法错误且后续恢复）。刷新页面后重复 `FORCE_INDEX` 查询结果一致，清理时 `DROP DATABASE ... CASCADE` 并删除临时角色。

## Gotchas

- 默认 TRUST 模式要求服务端启用 TLS。仅支持明文的本地库不能用于此默认路径。
- 原生 CockroachDB 当前快照可能阻塞等待未提交写入，独立连接观察事务时须设查询超时。
- 多条批量执行须先全选待执行 SQL；产品解析拒绝不能冒充预期原生错误，遇 session pool 上限须单独记缺陷并从对应语句继续。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 CockroachDB 隔离实例。
