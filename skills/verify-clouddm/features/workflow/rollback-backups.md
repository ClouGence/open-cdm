# 备份管理与数据回滚

用户可查找变更备份、预览和下载反向 SQL、按备份创建回滚工单，并在采集失败后查看报错与手动重试补采。

## Sub-features

- 插件可用性门控、关键词检索、`?keyword=` 路由直达、五态展示（准备中/采集失败/已提交/已过期/已删除）、`PREPARING` 3 秒自动轮询、分页与可见范围。
- 按备份编号预览（含带原 SQL 的注释头）、下载、多版本隔离、创建回滚工单并验证三行基线恢复与会话关闭日志。
- 采集失败悬浮/弹窗查看报错与手动触发重试补采（`POST /api/entry/approval/rollback/retryCapture`）。
- 手动删除确认、关联回滚工单保护、并发删除与权限拦截。

## How to get to it (user POV)

“数据访问 → 备份管理”打开 `/#/data-access/backups`，或从原工单详情顶部概览的“备份”链接进入 `/#/data-access/backups?keyword=<ticketBizId>`。原工单、回滚工单链接进入各自的 `/#/ticket/:id`。

## Driving it with Playwright

Preconditions: 无插件时可直接验证门控；完整端到端复测需通过环境变量 `CLOUDDM_ROLLBACK_PLUGIN_JAR` 指定匹配宿主的 `cdm-data-rollback-*.jar`（或 Console/Sidecar 已加载 `data-rollback` 插件），并具备工单读写权限。多账号隔离需覆盖主账号、两个同租户子账号 A/B 及无读取权限账号。

- **自动检查。**
  - 无插件门控：直接执行 `"$S/scripts/verify" "$BUILD" rollback-backups`（不设 `CLOUDDM_ROLLBACK_PLUGIN_JAR`）。核对不可用提示、侧栏未显示“备份管理”且未发 `/api/entry/approval/rollback/list` 请求，保留 `unavailable`，并将后续预览记为 `BLOCKED`。
  - 端到端实测：设置 `CLOUDDM_ROLLBACK_PLUGIN_JAR=/abs/path/to/cdm-data-rollback-0.1.0.jar` 后执行 `"$S/scripts/verify" "$BUILD" rollback-backups`。脚本会在隔离容器开启 MySQL `ROW` / `FULL` / `binlog_rows_query_log_events=ON` 并加载插件，依次验证：
    1. 偏好设置“工单 → 数据回滚”状态提示由未生效切为已生效；
    2. 写入三行基线 `demo_rollback_orders` 并执行含 `UPDATE`/`DELETE`/`INSERT` 的事务回滚工单，确认原工单顶部显 `备份 #<id>` 且无内联报错横幅；
    3. 点击 `备份 #<id>` 跳转 `/#/data-access/backups?keyword=<bizId>`，确认 `已提交` 标签（`<a-tag>`）、4 行备份、预览反向 SQL 与 `-- Rollback for statement #<n> (<KIND>): <原 SQL>` 注释头；
    4. 创建并执行回滚工单，逐列核对三行基线完全还原（含 `NULL`），验证关联回滚工单链接与“删除”取消/确认后切为中性灰 `已删除` 标签；
    5. 回收 `REPLICATION SLAVE` 触发真实 `采集失败`，核对“查看报错”弹窗，恢复权限后点击“重试”并通过 3 秒自动轮询恢复为 `已提交`；
    6. 验证暗色模式下 `已提交` / `已删除` 状态标签配色区分。
- **插件可用性、导航与筛选（扩展）。**
  - 检查 `dmConsoleSettings` 的 `pluginAvailability`：仅 `data-rollback === true` 且非桌面端、具备 `RDP_WORKER_ORDER_READ` 时显示侧栏“备份管理”；仅 Kafka 可用、回滚插件不可用或缺键或无读取权限时菜单隐藏，直达 `/#/data-access/backups` 显示不可用提示且不请求备份列表。
  - 按原工单号、标题、数据源查询，且支持路由 `?keyword=` 初始化与监听同步；“原工单”列仅展示可跳转工单号（按标题仍可命中）；数据源列左显单个 MySQL 图标、名称为不可点击纯文本（已删实例显无链接编号）；当前页面提供关键词搜索，不提供状态下拉筛选；状态列使用 `<a-tag>` 区分 `准备中`（蓝）/ `采集失败`（红，带悬浮 `Poptip` 告警图标）/ `已提交`（绿）/ `已过期` / `已删除`（中性灰）；快速切换筛选仅显示最后一次请求结果；中英文和窄屏下筛选、分页与操作列可达可横向滚动。
- **预览、多版本与 MySQL 三行基线端到端回滚（扩展）。**
  - 预览与多版本：“预览”“下载”复用 `.table-row-actions` 样式，预览头仅显示工单号与备份编号；同工单存在多个已提交执行任务时，核对各自备份编号、预览内容与下载文件互不串用；预览超过 256 KiB 时提示截断；反向 SQL 每段注释头格式为 `-- Rollback for statement #<order> (<INSERT|UPDATE|DELETE>): <单行清洗后的原 SQL>`；已有回滚工单后，原备份预览不再显示“创建回滚工单”，原工单与回滚工单链接互不混淆。
  - 端到端回滚：在专用 MySQL 测试库按主键排序核对 `demo_rollback_orders(id, amount, remark)` 初始严格为 3 行：`(101, 100.00, NULL)`、`(102, 200.00, '原始订单')`、`(103, 300.00, '对照订单')`（不符即停）。执行 3 条语句：
    `UPDATE demo_rollback_orders SET amount = amount + 10.00, remark = '已加运费' WHERE id IN (101, 102);`（影响 2 行）、`DELETE FROM demo_rollback_orders WHERE id = 102;`（影响 1 行）、`INSERT INTO demo_rollback_orders (id, amount, remark) VALUES (104, 88.00, '新增订单');`（影响 1 行）；确认执行时开启“数据回滚备份”（自动开启并锁定事务，显示规则见[工单详情、审批与执行](./ticket-detail.md)）。
  - 备份与恢复核对：上传校验通过后待采集记录转为 4 行“已提交”记录（保留期自发布时重算）；预览依次为删 104、插回更新后 102、恢复 102 与 101；点击“创建回滚工单”确认新附件可读且无过期/缺失提示，审批后开事务立即执行，4 条语句各影响 1 行；按主键逐列核对全表恢复原值（101 备注恢复 `NULL`、102 还原、103 未变、104 不存在）；原备份保留该回滚工单链接且重新预览不显创建按钮。
  - 会话关闭日志：无其他并发任务时段核对两张工单的 MySQL 会话创建/关闭日志，正常关闭应记 `INFO ... close dsObject.`，创建与关闭次数一致，无 `close ignored` 或 `close failed`。
- **手动删除保护、权限与异常采集重试（扩展）。**
  - 手动删除与保护：对无关联回滚工单的可丢弃备份点击“删除”，通用二次确认弹窗显示原工单号、备份编号与永久删除提示（无需手输编号，“删除备份”直接可用）；取消无请求且仍可预览下载；经授权确认仅发 1 次请求，刷新当前页后保留在列表并显示为 `已删除`，工单链接保留，不可预览/下载/删除/创建，原任务日志记录操作者与备份编号，原工单不可重跑。关联待执行回滚工单时“删除”禁用且悬停显原因，待回滚工单结束后恢复可删并保留双链接。双标签并发删除时第二次提示不可用并刷新。
  - 异常采集与手动重试：无实际数据变化（`NO_CHANGES`）会清理待采集记录，不出现备份行；准备中（`PREPARING`）与采集失败（`CAPTURE_FAILED`）记录均展示在备份管理中，页面在存在 `PREPARING` 行时每 3 秒自动轮询；`CAPTURE_FAILED` 行在状态旁显示悬浮报错图标，操作列显示“重试”（需 `RDP_WORKER_ORDER_REQUEST` 且未过期）和“查看报错”（打开 `采集失败原因` 弹窗展示完整 `<pre>` 错误信息）；点击“重试”调用 `POST /api/entry/approval/rollback/retryCapture`，提示已提交重新采集并切回 `准备中`，由 Sidecar 补采并在成功后转为 `已提交`，同时在 `AUTO_EXEC_JOB` 业务日志留痕；原工单详情不显示内联警告横幅，仅在顶部概览提供“备份”跳转链接并禁止重复执行原 SQL（见[工单详情、审批与执行](./ticket-detail.md)）。
  - 权限与状态：子账号 A 不可见同租户 B 的备份；无提交权限（缺 `RDP_WORKER_ORDER_REQUEST`）仍可预览本人有效备份或查看报错，但不能创建回滚工单、删除或重试；过期记录无预览/下载/删除/创建/重试入口；断网查询报加载失败，恢复后正常且不自动建单。

## Gotchas

未设置 `CLOUDDM_ROLLBACK_PLUGIN_JAR` 时脚本仅校验无插件门控并标记 `BLOCKED`；禁止在非隔离数据上确认删除业务备份。工单执行内回滚备份开关及详情约束见[工单详情、审批与执行](./ticket-detail.md)。
