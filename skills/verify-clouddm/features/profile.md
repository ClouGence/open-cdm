# 修改个人资料中的用户名

用户取消草稿时保留原名，保存后重新打开页面仍能看到新用户名。

## Sub-features

- `profile-cancel` 放弃编辑并核对原值。
- `profile-save` 保存显示名并核对持久化。

## How to get to it (user POV)

选择“设置 → 个人资料”，在 `/#/settings/profile` 的“账户信息”中点击“用户名”行的编辑图标。

## Driving it with Playwright

Preconditions: 使用向导创建的本地管理员，当前用户名非空且与本轮新值不同。

- **取消。** 执行 `"$S/scripts/verify" "$BUILD" profile`。在“用户名”行填入本轮 `codex_` 名称，点击“取消”。检查 `profile-draft` 和 `profile-cancelled`。刷新后页面和 `dm_auth_user.username` 都应为原值。
- **保存。** 重新编辑并点击“确定”。检查 `profile-edited`、`/api/entry/user/updateUserName` 成功响应和 `profile-saved`。刷新后页面与数据库均应为新值，登录账号仍是 `admin`。

## Gotchas

“账号”和“用户名”初始值都可能是 `admin`，必须限定字段行。成功提示无法证明持久化。不要在共享账号上运行，清理时整个临时库随容器移除。
