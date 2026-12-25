# SAP HANA 实例配置

从自建入口选择 SAP HANA ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-hana` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口 `30015`、地址/端口红色必填星号、租户与 Schema 中英文说明及后端默认驱动。
- 扩展复测。覆盖能力声明与格式化/对象脚本、表结构编辑与 DDL 转换、表数据编辑（含无键表与精度）及逐行 SQL 导出回放。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `Hana`，选中“SAP HANA”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `Hana` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `Hana` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-hana`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=Hana&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-hana-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-hana`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（入口、配置能力与格式化）。**
  - 正常新增入口可见 HANA（勿以直达路由替代），保存后重开及重启后新旧连接均保留驱动、租户/schema、TLS/SSH 配置；中英文切换下无裸 key 或英文夹带中文；地址/端口区域不显示租户端口示例、默认 `30015` 可改、两项均带红色 `*` 且清空时阻止测试/保存。
  - 工作台内 tenant 不可切换、schema 可切换，隔离级别不含 `READ UNCOMMITTED`；执行计划、取消、格式化按钮与服务端 `tab.support.format.conf` 一致（`Allow/Hint` 显示、`No` 不显示，跨 MySQL/Oracle/无格式化源切换不沿用上一 tab 能力）。
  - HANA SQL/SQLScript（含 `DO BEGIN ... IF/ELSEIF/ELSE/END IF; END;`、转义引号、Unicode、注释内分号、嵌套块注释、多行字符串）点击格式化作用于全文（即使选区在字符串/注释内），二次格式化幂等不增撤销步，一次撤销恢复全文；未闭合引号/块注释或缺 `END` 时保留原文并显示本地化错误。在 `1440×900`、`1024×768`、`390×844` 下检查中英文工具栏和诊断提示无遮挡。
- **扩展回归（结构编辑与七类对象脚本）。**
  - 打开列存表编辑页：列顺序不变，独立 UNIQUE 分开展示，索引唯一性与物理类型分离，表属性显示 `COLUMN`；无修改预览无 DDL；清空表/列注释生成 `COMMENT … IS NULL`，清空默认值生成 `ALTER … DEFAULT NULL`，不重写 identity 或重建无关 PK/UK/FK；唯一约束用 `DROP CONSTRAINT`，普通索引用 schema 限定 `DROP INDEX`，索引重排仅一次删建，支持 `ROW→COLUMN→ROW` 存储转换。
  - 边界与转换：新建表校验 `NVARCHAR(1/5000/5001)`、`DECIMAL(38,38)/(38,39)`、含空格/双引号/中文名及 `'O''Brien'` 转义；新 identity 用 `BY DEFAULT`，已有 identity 仅允许改注释、改类型/生成标记须明确拒绝；预览后制造同名索引冲突触发删成功建失败时明确报缺失、不声称整体回滚；删除/重命名两 schema 下同名索引按实际所属表校验权限与审核规则；同源 HANA→HANA 转换保留列序与约束，异构不可保真项明确拒绝。
  - 表、视图、过程、函数、触发器、序列、同义词七类对象均提供脚本获取（表为“获取 DDL”，其余为对应脚本入口），与 `SYS.GET_OBJECT_DEFINITION` 对照且触发器字符串分号未拆坏；过程/函数不展示创建/修改/编译入口，触发器不展示修改/编译入口，七类对象均不展示未实现的“属性”。
- **扩展回归（表数据编辑、无键表与 SQL 导出回放）。**
  - `fetchData` 为 `editorMode: RDB`，支持 SQL `WHERE`/`ORDER BY`；预览不含 `$rowid$`，UPDATE/DELETE 含完整复合主键且不拼接独立 UNIQUE；回读 `DECIMAL(38,8)`、`TIMESTAMP` 小数秒、十六进制二进制 `00FF` 与空值区分、默认值/显式 `NULL`/空字符串及仅 identity 表新增（修改 identity 禁用）；非法数字/奇数 HEX/8 位非零小数秒报错不变原值；视图只读；通用默认值/显式 NULL 契约见[表数据编辑器](sql-data.md)。
  - 无键表与可空唯一键：修改生成 `UPDATE TOP 1` 重复值最多改一行；删除校验匹配数，重复值删 0 行、唯一匹配删 1 行；旧值被另一会话改动后影响 0 行报错要求刷新；含 `NULL` 原值生成 `IS NULL`；LOB-only 表与键被截断/脱敏页面只读。
  - 批量 3 行新增第 2 行主键冲突时：第 1 行成功、第 2 行失败可编辑、第 3 行“未执行”（不回滚第 1 行、重试前先刷新核对）。
  - 结果区 SQL 导出目标选 HANA：禁止合并多行 `VALUES`，产出 UTF-8 逐行 `INSERT` 文件，引号/分号不拆坏语句，在隔离回放表粘贴执行一致；选中列被截断时导出明确失败不生成可下载文件；脱敏账号导出仍保持脱敏，只读账号写入被拒。

## Gotchas

- 不把 SYSTEMDB 端口当作 tenant SQL 端口；关闭结果页签不等于取消服务端导出转换。
- HANA 拆句与补全边界（`DO BEGIN ... END;` 块内分号不本地回退切分）另见[编辑、格式化与语句选择](sql-editor.md)。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 SAP HANA 隔离实例。
