# 表结构设计与 SQL 预览

进入已有表的设计页，筛选并核对字段。

## Sub-features

- `sql-design` 对象右键入口、表路径和列名筛选。
- 扩展复测。用独立表验证新建/编辑表、普通默认值/自定义表达式/虚拟列、约束/索引/存储类型、无修改空预览、DDL 转换与所属表权限校验。

## How to get to it (user POV)

打开 `/#/sql`，展开 `codex_mysql` 并双击 `codex_lab`。右键 `probe`，选择“设计表 → 列信息”。

## Driving it with Playwright

Preconditions: 本轮实例 `codex_mysql` 可用，测试库 `codex_lab` 内 `probe` 表有记录 `(1, cloudcheck)`，账号具备相应操作权限。

- **运行。** `"$S/scripts/verify" "$BUILD" sql-design`
- **核验。** 脚本核对表路径，在“搜索字段名”中填入 `label`，要求唯一行的字段名为 `label`。留存 `table-menu` 与 `columns`。
- **扩展回归（方言表结构设计专项）。**
  - **达梦默认值、虚拟列与定界符：** 核对详情仅单个“默认值类型”控件，`NULL`/`EMPTY STRING`/自定义默认值/虚拟列表达式映射与反复切换不残留，Schema 与表名仅单层双引号定界；完整断言见[达梦 实例配置](ds-dameng.md)。
  - **SAP HANA 结构编辑、对象脚本与 DDL 转换：** 核对无修改预览无 DDL、清空注释/默认值生成 `IS NULL`/`DEFAULT NULL`、独立 UNIQUE 与普通索引删建、`ROW↔COLUMN` 转换、长度/精度与 identity 边界、部分失败回读、所属表权限与同源/异构 DDL 转换；完整断言见[SAP HANA 实例配置](ds-hana.md)。
  - 通用流程：修改前先核对无修改预览为空，取消时核对原结构未变；受限账号在结构编辑页走“提交工单”路径的校验与 `contentType: "INLINE"` 回归见[从查询提交工单](sql-ticket-preview.md)。

## Gotchas

- 受方言限制的编辑能力单独记录。自动脚本不执行 DDL。
