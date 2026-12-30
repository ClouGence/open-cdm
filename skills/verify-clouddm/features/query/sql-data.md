# 表数据编辑器

从右键菜单打开数据编辑器，核对真实测试值和列操作。

## Sub-features

- `sql-data` 加载已知行、列菜单和排序入口。
- 扩展复测。验证全数据源统一的新增行契约（默认值、显式 `NULL`、空字符串、仅自增列、只读生成列过滤）、复制行与边界、批量部分失败一致性及权限限制。

## How to get to it (user POV)

打开 `/#/sql`，展开 `codex_mysql` 并双击 `codex_lab`。右键 `probe`，选择“编辑数据”，再右键 `label` 列。

## Driving it with Playwright

Preconditions: 本轮实例 `codex_mysql` 可用，测试库 `codex_lab` 内 `probe` 表有记录 `(1, cloudcheck)`，账号具备相应操作权限。

- **运行。** `"$S/scripts/verify" "$BUILD" sql-data`
- **核验。** 脚本确认网格值 `cloudcheck`，打开列排序菜单后按 Escape 退出。检查 `table-menu`、`loaded`、`column-menu`。
- **扩展回归（默认值、显式 NULL、空字符串与自增/只读列）。** 在隔离库准备 `cdm_edit_defaults_<suffix>`（`id INTEGER DEFAULT 1 PK`、可空 `label VARCHAR(40) DEFAULT 'fallback'`）、仅自增主键表 `cdm_edit_auto_<suffix>` 及含只读生成列/rowversion 的表（按 MySQL/Oracle/PostgreSQL/SQL Server 等受测方言分别验证，不以一库代全部）：
  - **全默认值新增：** 新增空行直接预览 SQL，传 `dmlType: INSERT` 不报空操作类型异常：MySQL 家族生成空列 `VALUES`，PostgreSQL/SQL Server 生成 `DEFAULT VALUES`，其余公共实现选可接受默认值列用 `DEFAULT`，只读伪列/生成列不进入 INSERT。
  - **未填 / 显式 NULL / 空串区分：** 分别以未填写（显 `DEFAULT`，SQL 省略或用 `DEFAULT`，刷新回读 `'fallback'`）、右键“设置为 NULL”（显 `NULL`，传 `null`，SQL 含该列及 `NULL`）、右键设空字符串（保留 `''`，按方言核对数据库实际存储，如 Oracle 空串语义）预览并保存，每步以刷新后数据库回读为准。
  - **状态边界：** 新增行依次设 `NULL` → 输入文本 → 清空文本 → 再设 `NULL`：`explicitNull` 不污染后续输入，清空后恢复默认语义；复制 `label` 为 `NULL` 的已有行改主键后保留显式 `NULL`，已有 `NULL` 行不因列有默认值而显示 `DEFAULT`；引号与 Unicode 转义不丢失。
  - **自增与只读列：** 仅自增表新增全空行预览保存仅增 1 行且回填或刷新可见生成键；只读生成列在新增/复制时均不提交；可写自增列显式 `NULL`/值按数据库原生规则执行，不在公共层静默改为默认值。
  - **分页、并发、失败与权限：** 空表/单行/跨页新增与复制遵循相同契约，窄视口与 200% 缩放下 `NULL`/`DEFAULT`/`AUTO` 占位无遮挡；两页签独立预览 `explicitNull` 不串行/串页签，关闭重开仅显库中真实数据；批量新增 3 行第 2 行重复主键时第 1 行成功、第 2 行失败且保留 `NULL`/默认意图、第 3 行未执行（网络异常先刷新再重试防重插）；仅查询账号不可绕过写入权限，只读列不可编辑。
  - 方言专项表数据编辑回归见[SAP HANA 实例配置](ds-hana.md)（RDB 精度、无键表 `UPDATE TOP 1`、逐行 SQL 导出回放）与[MongoDB 实例配置](ds-mongodb.md)（Table/Tree/Text 三视图、BSON、多类型 `_id`）。

## Gotchas

- 脚本只读。专用测试表之外不执行保存、删除或回放，每次新增场景后删除隔离测试行避免默认主键冲突。
- 数据库原生约束（如 `DEFAULT ON NULL`、Oracle 空字符串语义、identity 限制）由目标库决定，须以保存后刷新回读验证。
