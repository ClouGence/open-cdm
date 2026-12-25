# 自建 MySQL 实例配置

从自建入口选择 MySQL ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-mysql` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口为 `3306`。驱动选项应与该产品后端返回的默认驱动家族和版本一致。
- 扩展复测。连接 MySQL 8.0.13+ 隔离实例验证函数索引详情、混合列/表达式索引键顺序与行标识隔离，以及普通索引前缀长度与刷新恢复。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `MySQL`，选中“MySQL”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `MySQL` 产品插件。使用本轮临时 MySQL 和仅授权 codex_lab 的 lab 账号。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-mysql`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=MySQL&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-mysql-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-mysql`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（函数索引与混合索引详情）。** 在 MySQL 8.0.13+ 隔离 schema 创建 5 张表：
  - `test_soft_delete`（含纯表达式唯一键 `uk_role_privilege_active`：`((CASE WHEN deleted_at IS NULL THEN role_id ELSE NULL END))` 等两项）；
  - `mixed_first`（`UNIQUE KEY uk_mixed (tenant_id, ((CASE ...)))`）与 `mixed_last`（表达式在前、`tenant_id` 在后）；
  - `ordinary`（`UNIQUE KEY uk_columns (label(20), second_id)`、`KEY idx_label (label(10))`）；
  - `expression_normal`（非唯一表达式索引 `idx_expression` 与混合索引 `idx_mixed (id, ((ABS(role_id))))`）。
  - 在 `/#/sql` 依次单击展开各表，核对列、主键和全部索引均正常显示，不出现 null Map key 的 `JsonMappingException` 或错误弹窗，不改变已有查询草稿。对照 `INFORMATION_SCHEMA.STATISTICS`（按 `SEQ_IN_INDEX`）：混合索引保持原始列与表达式顺序、标记含表达式且保留唯一索引类型，但**不**转成基于列的行唯一标识（`tenant_id` 不得标为唯一行键）；普通索引保留前缀长度 `20`/`10` 且无表达式标记。刷新页面后重选各表展开一致、无持续加载或新增 Console 错误。行级测试连接与 IPv6 回归见[按实例测试连接](instance-test.md)。

## Gotchas

- MySQL 低于 8.0.13 无法创建函数索引夹具，须单独记录覆盖缺口。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 MySQL 隔离实例。
