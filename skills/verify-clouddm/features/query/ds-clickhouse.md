# ClickHouse 实例配置

从自建入口选择 ClickHouse ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-clickhouse` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口为 `8123`。驱动选项应与该产品后端返回的默认驱动家族和版本一致。
- 扩展复测。查询 `LowCardinality`、`Nullable`、参数化、几何与嵌套类型，验证结果读取、空串与 `NULL` 区分及驱动边界。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `ClickHouse`，选中“ClickHouse”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `ClickHouse` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `ClickHouse` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-clickhouse`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=ClickHouse&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-clickhouse-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-clickhouse`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（低基数与类型解包）。** 在隔离库建表包含 `String`、`LowCardinality(String)`、`LowCardinality(Nullable(String))`，写入普通英文、中文、`NULL` 与空串 `''` 三行并查询，同时对照 `CAST(... AS String / Nullable(String))`：两结果均返回三行，非空值一致、`NULL` 与空串可区分，不出现 `Unsupported LowCardinality(...) type.`；刷新重查一致且无持续加载。
- **扩展回归（参数化与嵌套类型）。** 逐条查询 `SimpleAggregateFunction(sum, UInt64)`（含 Nullable、Decimal、`groupUniqArrayArray(2)`）、`Enum8`/`Enum16`、UTC `DateTime`、`Point`/`Polygon`/`Ring`/`MultiPolygon`/`LineString`/`MultiLineString`、`Nested(id UInt8, name Nullable(String))`、`JSON(max_dynamic_paths=2)`、`INTERVAL 1 DAY`、`finalizeAggregation(sumState(toUInt64(42)))`，以及启用 `enable_time_time64_type=1` 时的 `toString(CAST('25:34:56.123456789' AS Time64(9)))` 和 `CAST('-01:02:03' AS Time)`：核对结果直接展示值（如 `Nested` 显示 `[(1, 中文), (2, null)]`，几何保留括号坐标），不出现 Java 对象地址或 `Unsupported`。通用结果网格、滚动与转置回归见[查询结果浏览与转置](sql-results.md)。

## Gotchas

- ClickHouse JDBC 0.9.7 已知驱动边界：直接读取原始 `AggregateFunction` 状态可能报 0 行，须以 `finalizeAggregation()` 或 Merge 函数读取；负数小数 `Time64` 会错误解码小数部分，需在服务端 `toString()` 转换（精度 0 正常）；`MultiPoint` 在驱动读元数据前即报不支持；服务端禁止的 `LowCardinality(Enum8)` 应报服务端错误。这些边界不计作原始类型读取通过。
- 连接或压缩协议失败不能当作 `LowCardinality` 类型读取复现证据。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 ClickHouse 隔离实例。
