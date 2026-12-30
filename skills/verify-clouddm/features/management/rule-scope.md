# 规则设置、范围与脱敏

管理员打开同一安全规则下的具体规则，核对配置和应用范围。

## Sub-features

- `rule-scope-1` 启用规则的只读详情
- `rule-scope-2` 范围检索和维护
- `rule-scope-3` 真实对象的审核、脱敏与豁免

## How to get to it (user POV)

安全规则 → 详情 → 详情或范围。对应 `/#/system/dmspec/:specId/rule/:ruleId/detail`、`/#/system/dmspec/:specId/rule/:ruleId/range`。旧链接省略 `/system`，应保留原查询参数。

## Driving it with Playwright

Preconditions: 隔离环境有新建安全规则权限，预置查询规则中有未弃用的条目。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" rule-scope`。新建独立的 `codex_spec_` 安全规则，按名字搜索，启用首个可用查询条目并刷新核对，再进入详情，返回并打开范围，核对两次地址中的规则 ID 一致，点击查询并比较 `detail` 与 `scope`。
- **只读与明细冲突。** 仅具只读权限（无 `DM_SECRULES_MANAGE`）时，安全规则明细保留查看与范围入口，隐藏设置按钮且禁用启用开关；管理员在已被隔离空环境引用的安全规则明细中尝试关闭已启用条目时弹出引用冲突，取消后状态保持不变（完整冲突浮层与环境权限断言见[安全规则清单与详情](security-specs.md)）。
- **HANA 规则范围解析。** 在隔离 HANA 规范中启用阻断规则（如无 WHERE 的 UPDATE/DELETE `allow=false`、以及仅作用于 `B.S` 的“查询不允许星号”）：无 WHERE 写语句及 `WITH C AS (SELECT ID,V FROM B.S) SELECT * FROM C` 均按真实物理表命中并阻断执行，展示规则名、行号与违规原因；带 WHERE 的合法写入与显式列查询通过，无关表不误命中 `B.S` 规则；无法解析或动态 SQL（如 `EXECUTE IMMEDIATE`）不得通过审核。读写与程序权限边界另见[单账号资源授权](account-grants.md)。
- **HANA 列血缘、脱敏与部分豁免。**
  - 为 `A.T.SECRET`、`B.S.SECRET`、`A.T."foo"`、`A.T.FOO` 及视图 `A.V.MASKED_VALUE` 配置全掩码，保留 `PUBLIC_VALUE` 不脱敏。执行别名、`UPPER`/表达式、JOIN、`*`、CTE、派生表、标量子查询、`UNION` 与视图查询：所有源自敏感列的结果均掩码，`PUBLIC_VALUE` 与常量不误掩码，输出列顺序与行数与原生一致；视图追踪至视图列（不展开视图定义、过程内部 SQL、SQLScript 变量或同义词；`CALL`/`DO` 走 JDBC 路径）。
  - 部分豁免：仅豁免 `A.T.SECRET` 时单列 `A.T.SECRET` 可见原文，但 `B.S.SECRET`、JOIN 拼接与 `UNION` 仍保持掩码；仅豁免 `"foo"` 不影响大写 `FOO`；全部来源均豁免后可见原文；撤销豁免后重新提交须立即恢复掩码。
  - 导出与表数据一致：查询结果导出文件内容与表数据读取页（JDBC 物理列来源）均保持与查询结果一致的脱敏，普通用户不得通过下载或编辑获取原文。
  - 未知来源与状态隔离：缺失表/列或未知 SELECT 来源必须报分析或授权错误，不得产生“零列但执行成功”或当作常量放行；空结果不报血缘缺失；多页签/schema 切换、分页、NULL/Unicode、刷新及断网恢复不串用来源或豁免状态。

## Gotchas

- 只查看配置不能证明 SQL 运行时生效；真实 HANA 实例、隔离规则与普通/部分豁免/全豁免多账号是扩展复测前提，不得用 root 账号替代。
- 清理 HANA 样本须先解除规范关联与临时豁免，再按视图、表、空 schema 顺序删除唯一前缀对象。
