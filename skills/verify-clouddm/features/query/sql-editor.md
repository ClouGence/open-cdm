# 编辑、格式化与语句选择

在 Monaco 编辑器格式化只读语句并撤销。

## Sub-features

- `sql-editor` Monaco 正文输入、格式化、撤销。
- 扩展复测。覆盖语法错误隔离与语句选择/本地回退、全局 SQL 编辑器字体一致性（可编辑/只读/Diff）、双向滚动条与执行信息终端层级、HTTP/Safari WebKit 剪贴板兼容，以及多方言（HANA/达梦/DB2/SQL Server）拆句、诊断与元数据补全。

## How to get to it (user POV)

打开 `/#/sql`，展开 `codex_mysql` 并双击 `codex_lab`。打开查询窗口，在编辑器输入 SQL，使用“格式”与撤销快捷键。

## Driving it with Playwright

Preconditions: 本轮实例 `codex_mysql` 可用，测试库 `codex_lab` 内 `probe` 表有记录 `(1, cloudcheck)`，账号具备相应操作权限。

- **运行。** `"$S/scripts/verify" "$BUILD" sql-editor`
- **核验。** 脚本输入小写单行 SELECT，选择“格式”，核对 FROM 独立成行和正文变化，撤销后应恢复单行。检查 `statement`、`formatted`、`undo`。
- **扩展回归（语句选择、错误隔离与本地回退）。**
  - 输入 `SELECT 1;`、`SELECT * FROM ;`、`SELECT version();`（空行分隔）：错误 SQL 显示红色诊断且不阻断其他语句；光标移至末条有效 SQL 时当前语句提示框（低对比度绿色细边、轻背景、4px 圆角）仅包围该句且只执行该句；非空手动选区优先于光标语句。
  - **边界与极限：** 字符串（`'a;b'`/`"c;d"`）与行/块注释内分号不切断语句；结尾分号属前一句；纯空白行无提示框，点击执行提示无可运行 SQL 且不发请求；200 条语句夹 1 条错误 SQL 在 `1440×900`/`1024×768`/`390×844` 下跟随流畅无横向溢出。
  - **竞态、断线与刷新：** 1 秒内反复删改错误语句并移动光标，迟到拆句响应不覆盖新光标提示框；断开 WS/阻断拆句请求时本地分号回退仍可选中有效 SQL，恢复后精准切分接管；刷新恢复含错误 SQL 的页签无需编辑即显示初始红色诊断。
- **扩展回归（全局字体、滚动条与执行信息层级）。**
  - **字体基准（`SQL_EDITOR_TYPOGRAPHY`）：** 依次读取 SQL 工作台、工单只读 SQL、CI/CD SQL 变更/Diff 弹窗和 SQL 管理日志详情（控制台 Diff 与工单只读）内 `.view-line`、语法 token 与行号计算样式：统一 `Menlo, Monaco, Courier New, monospace`、默认 `14px`、字重 `400`（关键字高亮不加粗）、行高 `21px`、字间距 `0`；Diff 外层显式带 `sql-editor-typography` 且左右一致；工作台切字号 `12`/`16`/`20px`（仅 AI SQL 同步）不污染只读编辑器（保持 `14px`），断网重试/刷新重开后不闪回粗体或 `12px`。
  - **双向滚动条与终端层级：** 纵向轨道宽 `5px`、横向轨道高 `8px`，圆角滑块随深浅主题变化且不遮挡 SQL/行号；执行信息使用统一等宽 `14px/21px`，提示符与 SQL 同行、关键字蓝色、时间/普通中性色、错误深红，右侧操作栏宽 `44px`、三个 `28px` 方形按钮居中纵间距 `8px` 且滚动时常显。
- **扩展回归（HTTP 与 WebKit 剪贴板兼容）。**
  - 通过局域网 IP HTTP 与 `localhost` 分别操作可编辑 SQL、AI 只读 SQL、工单/CI/CD Diff：初始化、点击、方向键、多行选择、系统复制/粘贴、撤销/重做与刷新均不报 `navigator.clipboard`/`ClipboardItem`/`write` 异常；Safari/WebKit 在 HTTP 下不注册故障图片剪贴板监听器、安全上下文保留原生兼容；全新标签先开只读/Diff 再开可编辑（及反序）均通过统一 `monaco.js` 入口初始化且禁止编辑区保持只读。
- **扩展回归（多方言拆句、诊断与字段补全）。**
  - **HANA：** `DO BEGIN SELECT 'a;b' AS V FROM DUMMY; SELECT 2 AS V FROM DUMMY; END;` + 独立 `SELECT 3`，服务端拆句整块保留为一个单元，缺 `END` 或断网无当前版本有效范围时不回退选块内片段且禁用光标执行（手动选区仍可提交）；别名列补全仅返回授权对象且带引号，emoji 后错括号诊断位置准确。
  - **达梦：** `VALIDATE` 合法语句（`WITH C AS ...`、`FETCH FIRST 10 ROWS ONLY`、`UPDATE ...`）无误报，错误语句 `SELECT * FROM;` 标红且修复/刷新后清除，字符串分号不误拆；隔离表与视图输入 `WHERE NA` / `v WHERE v.NA` 均补全真实列 `NAME`（无 `DmMetaProviderUtils.parseIdentity` 异常）。
  - **DB2：** 在 `SYSIBM.SYSDUMMY1` 后输入 `WHERE IBM`、`ORDER BY IBM`、`d WHERE d.IBM` 按 `Ctrl+Space` 均补全真实列 `IBMREQD`（无 `fetchSelectObject` `UnsupportedOperationException`）。
  - **SQL Server：** 表名/字段/别名/视图补全回归见[SQL Server 实例配置](ds-sqlserver.md)。

## Gotchas

- 快捷键要作用于编辑器。自动脚本未读写系统剪贴板；无头浏览器或缺失 WebKit/LAN HTTP 工具时须单独标记剪贴板实测缺口。
- SQL 编辑器字号偏好持久化与执行中结果标签回归另见[查询结果浏览与转置](sql-results.md)与[执行 SQL 与核对消息](sql-execute.md)。
