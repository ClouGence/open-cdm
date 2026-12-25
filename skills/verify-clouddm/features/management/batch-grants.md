# 批量授权与移除

管理员选择一组账号，为其追加或移除资源权限。

## Sub-features

- `batch-grants-1` 授权方式和操作用户
- `batch-grants-2` 批量授权树、移除预览与提交

## How to get to it (user POV)

管理 → 账户 → 批量授权，依次进入 `/#/manager/account/batch_authorization`、`/#/manager/account/batch_authorization/permissions`。旧地址 `/#/system/account/authdm/batch` 需要对应账号与操作参数。

## Driving it with Playwright

Preconditions: 有批量授权权限，测试账号启用。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" batch-grants`。创建并检索临时账号，选择“移除权限”，只选本次账号，核对 `selected` 中已选数量为一。下一步检查 `permissions` 的数量、移除预览按钮。
- **批量选择与隔离提交流程。** 分别选择两个启用账号及已禁用账号，核对全选、清除和禁用约束。在隔离环境对样本表追加 READ 后逐个回查，再执行批量移除并确认无关授权保留；非隔离环境仅停留在预览后退出，不提交变更。
- **时间契约、布局与权限。** 批量授权的时间范围（永久/一天/一周/一月/一年/自定义、仅开始/仅结束）沿用毫秒时间戳契约 `startTimeMs`/`endTimeMs`（不含旧字符串字段），返回上一步保留已选资源与时间。资源树响应式断点、只读账号（无 `RDP_AUTH_MANAGE`）限制与预览校验同[单账号资源授权](account-grants.md)。

## Gotchas

- 脚本不提交权限变更；无用户时不能跳过第一步拼接 UID 充当选择结果。
- 批量场景预览验证不能替代隔离环境下的服务端提交与逐账号回查。
