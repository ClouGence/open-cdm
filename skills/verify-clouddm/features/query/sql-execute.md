# 执行 SQL 与核对消息

在真实 MySQL 上执行只读查询，核对业务结果与执行信息。

## Sub-features

- `sql-execute` 提交只读语句、核验已知值、切换到执行信息。
- 扩展复测。验证执行中临时编号结果标签、多语句与选区执行归属、中断与服务断连恢复及执行信息终端层级。

## How to get to it (user POV)

打开 `/#/sql`，展开 `codex_mysql`。双击 `codex_lab`，输入 `SELECT id,label FROM codex_lab.probe WHERE id=1;`，点击“执行”。

## Driving it with Playwright

Preconditions: 本轮实例 `codex_mysql` 可用，测试库 `codex_lab` 内 `probe` 表有记录 `(1, cloudcheck)`，账号具备相应操作权限。

- **运行。** `"$S/scripts/verify" "$BUILD" sql-execute`
- **核验。** 脚本核对 `statement`、`result` 和 `messages`，要求结果单元格出现 `cloudcheck`，切换“执行信息”可见 `probe`。
- **扩展回归（执行中结果标签与多语句/中断）。**
  - 执行慢查询 `SELECT SLEEP(10) AS pending_check;`：立即生成连续编号的临时结果标签，尺寸与同位数已完成结果标签一致（状态切换不跳动），旋转图标与阶段提示居中紧凑、无骨架且不遮挡编辑器；等待期间可切看已有结果/执行信息；临时标签不触发导出、分页、关闭缓存接口，且不显示转置入口；返回后同一编号切换为真实表格并恢复转置。
  - 全选两条语句 `SELECT 1 AS first_result; SELECT SLEEP(10) AS second_result;` 执行，核对结果标签依次连续不重号；执行无结果语句（如 `DO 1;`）、错误语句或点击“中断”并确认后，临时标签消失、已有结果保留、错误/中断信息记录在“执行信息”。
- **扩展回归（执行中服务断开与恢复）。**
  - 新建独立查询页签执行 `SELECT SLEEP(30) AS ui_disconnect_check;`，出现等待标签后停止当前精确后端服务：等待标签结束不永久 loading，执行与中断按钮禁用，SQL 草稿保留；回实例页搜索失败正常报错并结束 loading；重启就绪后无需重建草稿即可搜索实例并在原页签执行 `SELECT 1 AS ui_reconnected;` 返回 `1`。
  - 语句错误隔离、手选优先与执行信息终端排版回归见[编辑、格式化与语句选择](sql-editor.md)；结果网格滚动、转置、复制完整单元格、布局收起/最大化与语句改写回归见[查询结果浏览与转置](sql-results.md)。

## Gotchas

- 编辑器出现 SQL 文本不能证明已执行。要核对结果值和相应的执行信息。
- 服务断开场景仅在隔离本地实例上停止准确后端进程，不以只读 CSS 或前端 mock 代替真实断连。
