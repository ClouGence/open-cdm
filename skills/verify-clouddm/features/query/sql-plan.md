# 查询执行计划

为只读查询生成执行计划。

## Sub-features

- `sql-plan` 发起计划请求、定位计划页签、核对结果网格。
- 扩展复测。对比带主键条件与无条件查询，查看访问路径和估算行数，核对执行信息与所选语句相符。

## How to get to it (user POV)

打开 `/#/sql`，展开 `codex_mysql` 并双击 `codex_lab`。输入 `SELECT id,label FROM codex_lab.probe WHERE id=1;`。在查询工具栏点击“执行计划”。

## Driving it with Playwright

Preconditions: 本轮实例 `codex_mysql` 可用，测试库 `codex_lab` 内 `probe` 表有记录 `(1, cloudcheck)`，账号具备相应操作权限。

- **运行。** `"$S/scripts/verify" "$BUILD" sql-plan`
- **核验。** 脚本准备查询 `probe` 的 SELECT，点击计划按钮，在结果区等待“执行计划”标记和实际结果单元格，留存 `statement` 和 `plan`。

## Gotchas

需数据源支持 EXPLAIN。不要将普通查询结果当成执行计划。
