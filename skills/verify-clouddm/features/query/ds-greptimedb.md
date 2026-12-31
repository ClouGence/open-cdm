# GreptimeDB 实例配置

从自建入口选择 GreptimeDB ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-greptimedb` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口为 `4002`。驱动选项应与该产品后端返回的默认驱动家族和版本一致。
- 扩展复测。验证建库/表/视图 DDL 后对象树自动更新、同键覆盖与 `append_mode` 删除边界、写回包丢失提示、表级权限申请审批及 `SELECT` 限行改写。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `GreptimeDB`，选中“GreptimeDB”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `GreptimeDB` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `GreptimeDB` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-greptimedb`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=GreptimeDB&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-greptimedb-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-greptimedb`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（DDL 自动刷新对象树）。** 编辑实例改名核对列表更新；工作台查询 `SELECT pkg_version FROM information_schema.build_info` 核对版本（如 `1.3.0`）。依次执行建库、建表（含 `ts TIMESTAMP(3) TIME INDEX`、`host STRING`、`reading DOUBLE`、`PRIMARY KEY (host)`）、增列 `humidity`、删列（重复删列报数据库错误且列列表不变）、`CREATE VIEW`、`DROP VIEW`、`DROP TABLE`、`DROP DATABASE`：不点击手动刷新，对象树及展开中的列节点应自动增删；表右键“获取DDL语句”含 `TIME INDEX` 与 `PRIMARY KEY`，视图右键“获取创建语句”含视图名与源表。
- **扩展回归（写入边界与回包丢失）。** 同 `host`+`ts` 写入两次后仅存一行且为第二次值；无 `WHERE` 的 `DELETE` 报错且行数不变，带键条件删除后行数为 0；`WITH ('append_mode'='true')` 表按时间+标签删除须被数据库拒绝且行保留。故障代理转发单条 `INSERT` 至 `append_log` 后丢弃成功回包并断连：执行信息显示“写入结果未知”并进入终态、代理仅收到一次写入，重连查询确认仅一行。
- **扩展回归（表级权限申请与审批）。** 无授权子账号看不到测试实例，从空态“申请数据源权限”可定位具体表路径；仅授 `metrics` 表级 DQL 后对象树只列已授权表，越权查 `denied`、写 `metrics`、改表分别报 `DM_QUERY`/`DM_DML`/`DM_DDL` 权限不足；从表右键“申请权限”自动定位后改选 `denied` 提单审批生效，未授权表仍不可见且写入仍被拒。
- **扩展回归（SELECT 限行改写）。** 在“偏好设置 → 数据查询”将“最大记录数”设为 `3`、关闭“禁用 SELECT 自动改写”，用 5 行数据核对“实际执行内容”：`ORDER BY ts` → 末尾 `LIMIT 3`（3 行）；`LIMIT 99 OFFSET 1` → `LIMIT 3 OFFSET 1`（3 行）；`LIMIT 2 OFFSET 1` → `LIMIT 2 OFFSET 1`（2 行）；`OFFSET 1` → `OFFSET 1 LIMIT 3`（3 行）；`LIMIT ALL OFFSET 1` → `LIMIT 3 OFFSET 1`（3 行）；子查询 `(SELECT * FROM metrics LIMIT 99)` 保留内层 `LIMIT 99` 仅外层加 `LIMIT 3`；`INSERT INTO <目标表> SELECT * FROM metrics` 不改写且写入全部 5 行。开启“禁用 SELECT 自动改写”后 SQL 保持原样且平台仍只收集 3 行，测完恢复偏好并清理对象。

## Gotchas

- 多条语句一起执行须先全选再点“执行”；测试后清理临时库/表/视图、测试数据源、权限与临时账号。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 GreptimeDB 隔离实例。
