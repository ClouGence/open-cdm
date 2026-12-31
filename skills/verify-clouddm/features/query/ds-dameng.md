# 达梦 实例配置

从自建入口选择 达梦 ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-dameng` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口为 `5236`。脚本核对默认驱动为 `Dameng JDBC Driver 8.1.5.45`，并确认下拉列表保留 `8.1.3.140`。
- 扩展复测。新建表验证普通默认值（`NULL`/`EMPTY STRING`/自定义）、虚拟列与单层标识符定界；工作台验证 `VALIDATE` 语法诊断与表/视图字段补全。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `Dameng`，选中“达梦”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `Dameng` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `Dameng` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-dameng`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=Dameng&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-dameng-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-dameng`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（表编辑器默认值、虚拟列与定界符）。** 在隔离达梦 Schema 打开新建表页签（不点“立即执行”）：
  - 空列表显示“共 0 个字段”；新增 `VARCHAR(255)` 字段并打开详情，仅展示一个“默认值类型”控件（普通默认值下仅一个默认值选择控件，无冲突顶层单选组）。
  - 依次配置并预览：① 普通默认值 `(NULL)` → `DEFAULT NULL`（无 `UnsupportedOperationException`）；② 普通默认值 `(EMPTY STRING)` → `DEFAULT ''`；③ 普通默认值“自定义”输入 `codex_default` → `DEFAULT 'codex_default'`（不退化为 `DEFAULT NULL`）；④ 虚拟列表达式 `UPPER('codex')` → `AS (UPPER('codex'))`（无 `DEFAULT NULL` 或残留自定义值）。连续两次预览及“自定义 → 虚拟列 → 普通 NULL”反复切换后只保留最新模式 SQL。
  - 在 Schema（如 `PIKA`）新建两列 `id`（设主键）和 `column_name`、表名 `table_name` 并预览：`CREATE TABLE` 包含单层定界 `"PIKA"."table_name"`、`"id"`、`"column_name"` 与 `PRIMARY KEY("id")`，不得出现 `""PIKA""` 或 `""table_name""` 双层定界符。
  - 仅查询权限账号进入新建表保持原有 DDL 权限限制、不抛内部异常；后端停服时预览报错且无永久 loading，恢复刷新后可重建预览。
- **扩展回归（语法诊断与表/视图补全）。** 见[编辑、格式化与语句选择](sql-editor.md)中的达梦 `VALIDATE` 语法诊断、错误隔离及普通表/视图列补全检查（排除 `DmMetaProviderUtils.parseIdentity` 异常）。

## Gotchas

- 表编辑器默认值校验仅做 SQL 预览、不执行 DDL；测试后刷新新建表页签恢复“共 0 个字段”。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 达梦 隔离实例。
