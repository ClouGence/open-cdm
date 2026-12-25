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

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" preference-approval`。核对 `tab=approval` 及五个分区。修改工单附件大小，取消并确认原值恢复，刷新核对页签。
- **插件可用性与保留边界。** 核对 `dmConsoleSettings.pluginAvailability['data-rollback']`：仅当为 `true` 时回滚备份入口可用，缺失或仅 Kafka 可用时隐藏备份管理菜单且直达 `/#/data-access/backups` 提示不可用、不请求列表。备份文件上传校验通过后才生成“已提交”记录并起算保留时长；“已过期”与“已删除”记录无预览、下载、删除或创建回滚工单入口；关联待执行回滚工单时“删除”禁用且悬停显示原因，待工单结束后恢复可删。
- **回滚与偏好联动复测。** 在隔离环境分别验证附件上限、回滚开关与保留时长、DML 分析阈值、AI 选择与超时、状态同步周期。使用专用 MySQL 三行基线上传 UTF-8 变更 SQL（含 `UPDATE`/`DELETE`/`INSERT`）并开启事务与回滚备份执行，核对生成 4 行备份、预览/下载反向 SQL、创建并执行回滚工单后逐列还原（含 `NULL` 值）且原备份不再显示“创建回滚工单”，同期日志中 MySQL `close dsObject.` 创建与关闭次数一致（无 `close ignored`/`close failed`）；采集失败或提交待确认工单显示警告且禁止重复执行业务 SQL。完整备份管理校验见[备份管理与数据回滚](../workflow/rollback-backups.md)。

## Gotchas

- 插件不可用时单独记录控件限制；附件草稿验证不代表已执行工单或回滚。
- 仅在获准执行的专用隔离库验证真实回滚与删除，完成后恢复全部偏好原值。
