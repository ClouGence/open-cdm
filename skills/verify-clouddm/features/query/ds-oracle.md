# Oracle 实例配置

从自建入口选择 Oracle ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-oracle` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口为 `1521`。驱动选项应与该产品后端返回的默认驱动家族和版本一致。
- 扩展复测。使用无 `DBA`/`SELECT_CATALOG_ROLE`/`SELECT ANY DICTIONARY` 的普通数据库账号验证表/视图列元信息（防 `ORA-00942`）、跨属主同名表边界、角色/DBLink/Job 受限元信息与刷新恢复。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `Oracle`，选中“Oracle”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `Oracle` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `Oracle` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-oracle`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=Oracle&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-oracle-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-oracle`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（普通账号表/视图列与属主边界）。** 在测试 PDB 创建独立 owner 与 reader 账号（仅 `CREATE SESSION` 及受限配额，确认均无 `DBA`/`SELECT_CATALOG_ROLE`/`SELECT ANY DICTIONARY` 且查 `SYS.DBA_TAB_COLS` 被拒）：
  - owner 建表 `C425_COLUMNS`（`ID` identity PK、`LABEL VARCHAR2(40 CHAR) DEFAULT 'hello' NOT NULL` 带中文注释、`AMOUNT NUMBER(10,2)`、`NOTE NVARCHAR2(20)`、虚拟列 `DOUBLED`、函数索引 `UPPER(LABEL)` 产生隐藏 `SYS_NC` 列）、视图 `C425_VIEW`（选 `ID`/`LABEL`）和未授权表 `C425_PRIVATE`，仅向 reader 授予 `C425_COLUMNS`/`C425_VIEW` 的 `SELECT`；reader 另建同名 `C425_COLUMNS`（仅含 `READER_ONLY` 列）。
  - 以 reader 注册临时数据源并在 `/#/sql` 打开 owner schema → 右键 `C425_COLUMNS` → “设计表”：无 `ORA-00942`，按序显示 5 个可见列（`ID`/`LABEL`/`AMOUNT`/`NOTE`/`DOUBLED`），隐藏 `SYS_NC` 列不出现，中文注释、主键/非空、默认值 `'hello'`、40 字符长度与精度 `(10,2)` 与库一致（不提交 DDL）。
  - 核对 `C425_VIEW` 的 2 列；切换 reader schema 核对同名表仅见 `READER_ONLY` 列且与 owner 表不混淆；`C425_PRIVATE` 不可见；对照管理员连接表/视图元信息仍完整。
- **扩展回归（受限管理元信息与刷新恢复）。**
  - reader 切到对象类型“角色”再切回“表”并刷新：无 `DBA_ROLES` 权限时不报错不拖垮工作台（角色列表为空），切回表仍可浏览，管理员仍可见角色；普通 owner 可读取私有 DBLink 与远期 no-op `DBMS_JOB` 详情（不打开 DBLink、不运行 Job）；非字典权限拒绝的其他 SQL 错误仍正常传播。
  - 刷新页面、重开表结构、反复在表/视图/角色间切换并执行 `SELECT USER FROM DUAL`：列元信息与查询持续可用，角色不可见不弹出连接失败横幅，驱动/连接错误仍与空角色列表区分。测试后移除临时数据源与测试用户。

## Gotchas

- 须核对真实 Oracle 服务端版本，不可用高版本结果替代 11g 或 YashanDB 实测。
- 共享 `loadColumns` 辅助方法在显式请求不存在的表时存在既有的 NPE 边界，需单独记录，不可据此宣称空列行为通过。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 Oracle 隔离实例。
