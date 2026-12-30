# 工单偏好

管理员设置工单附件、回滚、SQL 分析、AI 分析与同步周期。

## Sub-features

- `preference-approval-1` 附件大小和回滚上限、保留时长
- `preference-approval-2` DML 分析条数与语句大小
- `preference-approval-3` AI 引擎、超时和状态同步

## How to get to it (user POV)

设置 → 偏好设置 `/#/settings/preferences` → 工单。

## Driving it with Playwright

Preconditions: 有偏好设置读写权限。完整验证需回滚插件、专用实例和测试 AI 引擎。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" preference-approval`。核对 `tab=approval` 及五个分区。核对新装环境工单附件默认 64 MB，修改并取消后确认恢复 64 MB，刷新核对页签。
- **上传边界复测。** 在隔离实例先下调至 20 MB，再保存 64 MB，刷新后核对工单附件配置和导入提示。上传 63 MB 的 CSV、SQL，核对字段映射和 SQL 预览。文件恰好 64 MB 时，含表单字段和分隔符的请求超过 64 MB，应由服务端拒绝。文件多 1 字节时应由前端拦截。最后恢复原设置。
- **插件可用性、状态提示与保留边界。**
  - “数据回滚”分区顶部状态提示（`.preference-section-status`）区分三态：插件未加载时显“插件未加载，配置未生效。”且 3 个控件全部禁用；插件已加载但“启用”开关关闭时显“当前配置未生效。”且 `单个工单回滚 SQL 大小上限`（1–2048 MB，默认 500）与 `备份保留时长`（1–8760 小时，默认 168）保持禁用；开启并保存后显“当前配置已生效。”。
  - 核对 `dmConsoleSettings.pluginAvailability['data-rollback']`：仅当为 `true` 且非桌面端、具备 `RDP_WORKER_ORDER_READ` 时侧栏显示“备份管理”，否则隐藏菜单且直达 `/#/data-access/backups` 提示不可用、不请求列表。
  - 事务提交前写入 `PREPARING` 备份记录，备份文件上传校验通过后转为“已提交”并自此时重算保留时长；“已过期”与“已删除”记录无预览、下载、删除、创建或重试入口；关联待执行回滚工单时“删除”禁用且悬停显示原因，待工单结束后恢复可删。
- **回滚与偏好联动复测。** 在隔离环境分别验证附件上限、回滚开关与保留时长、DML 分析阈值、AI 选择与超时、状态同步周期。使用专用 MySQL 三行基线执行变更 SQL（含 `UPDATE`/`DELETE`/`INSERT`）并开启回滚备份（自动锁定事务），核对生成 4 行备份、预览/下载反向 SQL（含原 SQL 注释头）、创建并执行回滚工单后逐列还原（含 `NULL` 值）且原备份不再显示“创建回滚工单”，同期日志中 MySQL `close dsObject.` 创建与关闭次数一致（无 `close ignored`/`close failed`）；采集失败详情与手动重试在备份管理展示，原工单仅保留顶部备份链接并禁止重复执行业务 SQL。完整备份管理校验见[备份管理与数据回滚](../workflow/rollback-backups.md)。

扩展复测：启用 Online DDL 插件后检查工单偏好中的四个高级参数。修改并保存每批复制行数，再刷新确认持久化且回滚备份设置未变化。禁用该插件后确认这四项隐藏，回滚备份配置仍可单独使用。

## Gotchas

- 插件不可用时单独记录控件限制；附件草稿验证不代表已执行工单或回滚。
- 仅在获准执行的专用隔离库验证真实回滚与删除，完成后恢复全部偏好原值。
