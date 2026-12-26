# 单账号资源授权

管理员从目标账号进入资源树，设置对象权限与生效时间。

## Sub-features

- `account-grants-1` 对象过滤、已授权与未授权筛选
- `account-grants-2` 有效时间、授权预览、提交与复查
- `account-grants-3` 内置函数、HANA 查询和程序的权限边界

## How to get to it (user POV)

管理 → 账户 → 授权，进入 `/#/system/account/authdm/:uid`。旧入口 `/#/system/authdm` 也承载授权界面，需单独核对身份及上下文。

## Driving it with Playwright

Preconditions: 存在可新增的账号、授权管理权限和已展开可见的 `codex_mysql` 实例。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" account-grants`。通过列表创建并定位专用账号，点击“授权”，检查面包屑“账号 / 授权”、目标路由和“授权预览”。在“过滤对象”先查不存在的实例，再查真实名称；核对 `no-match` 和 `filter` 差异，清空后点击命中实例，核对 `cleared` 中的当前资源路径、权限树同步及禁用页签不可点击。
- **有效时间与毫秒契约。** 在隔离库勾选样本表 READ，依次切换永久、一天、一周、一月、一年和自定义（按钮选中态与 `aria-pressed` 一致，自定义起止时间纵向排列不重叠），核对“全部资源”开关、页脚“授权预览”与“上一步”保留选择。申请与管理员授权请求须使用整数毫秒字段 `startTimeMs`/`endTimeMs`（或 `null`，不含旧 `startTime`/`endTime` 字符串；边界含 `0`、仅开始、仅结束），刷新及跨时区（UTC、Asia/Shanghai、America/New_York）回显同一时间点；旧工单字符串时间详情统一返回毫秒。
- **Kafka Topic 与实例继承。** 在专用 Kafka 实例展开节点，仅展示 Topic 授权节点；单选一个 Topic 勾选读取，右侧显示“Topic 权限”（读取/管理），预览与保存路径仅含该 Topic 名。切至关系表确认显示“表权限”再切回 Topic 无状态串用；追加实例读取后确认 Topic 标明继承，最后恢复原授权。
- **普通内置函数权限边界。** 仅授予样本表 READ（无 PROGRAM、无实例/库/模式 READ 及 WRITE/MANAGE）的普通账号：
  - 标量、聚合、窗口及方言内置函数（如 `COUNT`/`SUM`/`LOWER`/`ROW_NUMBER`、SQL Server `DATETRUNC`/`CAST`/`CONVERT`、PG `date_bin`、MariaDB `JSON_DETAILED`/`ADD_MONTHS`、ClickHouse `sumIf`、CockroachDB `fnv32`、GP/Cloudberry `linear_interpolate`/`complex`/`median`、TiDB `APPROX_COUNT_DISTINCT`、StarRocks `BITMAP_COUNT`、PolarDB-X `TO_MONTHS`/`TIME_TO_TSO`、OceanBase MySQL `TIME_TO_USEC`、OceanBase Oracle/YashanDB `WM_CONCAT`）无需 `PROGRAM` 即可成功；数据源版本为空时按实际元数据解析主版本族（同主版本共享目录，未知版本或未收录旧主版本仍受保护）。
  - 元数据函数（`VERSION`/`TIDB_VERSION`/`has_schema_privilege`）与 `LAST_INSERT_ID()` 读取无需 `PROGRAM`；`LAST_INSERT_ID(1)` 写入保留 Session CONFIGURE/MANAGE。
  - 负例须在到达数据库前拒绝：未授权表（直接或子查询）拒 `DM_QUERY`；自定义函数（直接、嵌套于内置函数、显式模式限定或引号包裹如 `dbo.LOWER`/`[LOWER]`）拒 `DM_PROGRAM`；管理/文件函数（如 `pg_terminate_backend`、`sys.sp_configure`、`LOAD_FILE`、`crdb_internal.force_error`、`SLEEP(0)`、`RELEASE_LOCK`）保留 `MANAGE`/`MAINTAIN`/`UNSAFE`/`PROGRAM`。
  - 资源目标校验：配置读取函数（如 Dameng `SF_GET_PARA_VALUE(1, 'MAX_SESSIONS')`、PG `current_setting`、SQL Server `SESSION_CONTEXT`）按实际配置键拒绝 `DM_QUERY`（非函数 `PROGRAM`），临时授予实例 READ 后成功，撤回后若 UI 合并了下级授权须显式恢复单表 READ 并复核拒绝恢复；特权读取（ClickHouse `getSetting`、GP/Cloudberry `gp_read_error_log`）同时保留 `PROGRAM` 与目标 READ；非执行 `EXPLAIN` 对函数按 CALL 处理（文件表函数保留 File READ）。
  - YashanDB Oracle 数据源表单的 Parser Engine 仅保留 `Oracle SQL` 单一选项；每次提交前确认当前查询页签的数据源与地址、完整选中单条 SQL 并等待终态结果，刷新后重跑一条正例与一条 `PROGRAM` 负例。
- **HANA 查询与程序权限。** 使用 DB 可写 + 平台仅 A.T READ 账号：`SELECT * FROM A.T` 成功，`CALL A.P()` 无 PROGRAM 拒绝、授 PROGRAM 后返回结果；间接引用（`WITH C AS (SELECT * FROM B.S)`、JOIN、`EXISTS`）拒真实对象 `B.S`（非 CTE/别名）；写操作（`UPDATE`、`UPDATE ... FROM`、`MERGE`、`DO BEGIN SELECT ...; UPDATE ...; END;`）均整句拒绝且不产生数据变更（反向对照平台 WRITE + DB 只读由数据库拒绝，不伪报成功）；动态/非法语句（`EXECUTE IMMEDIATE`、`REMOTE.S.T`、`:UNDECLARED`、语法错误、`SET SCHEMA B`）报分析错误且保持当前编辑器 schema，撤销临时 READ 并刷新后不复用旧结果。规则范围校验见[规则设置、范围与脱敏](rule-scope.md)。
- **响应式与只读权限。** 依次核对 `1512×982`、`1440×900`、`1209×786`、`1152×720`、`1008×655`、`960×600`、`390×844` 及 `1280px`/`1024px`/`768px` 断点：宽屏三列带拖拽分隔条；中等视口树左权限右、选项区移至权限下方两列且无分隔条；`<1024px` 树与权限上下排布，窄屏选项单列；资源树独立纵向滚动、长名省略、无整页横向滚动条，刷新/缩放/返回不残留旧列宽。只读账号（无 `RDP_AUTH_MANAGE`）即使带 `?type=edit` 也锁定资源/时间/全部资源开关且无预览/提交入口；无权限账号隐藏入口且深链接不可见数据。

## Gotchas

- 过滤只覆盖已展开节点；跨实例、跨账号、不同 SQL 方言须独立复测，主账号成功不能证明子账号权限。
- 授予上级实例 READ 后撤回时，授权树可能合并下级单表授权，复测前务必核对已保存资源树。
- 批量授权与子账号自助申请边界另见[批量授权与移除](batch-grants.md)、[我的权限与权限申请](permissions.md)。
