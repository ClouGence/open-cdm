# 账号安全偏好

管理员调整密码过期天数、复杂度策略和最小长度。

## Sub-features

- `preference-account-1` 密码策略表单
- `preference-account-2` 最小长度草稿取消、刷新

## How to get to it (user POV)

设置 → 偏好设置 `/#/settings/preferences` → 账号安全，旧入口 `/#/system/preference`。

## Driving it with Playwright

Preconditions: 主账号具备偏好设置读写权限。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" preference-account`。核对“密码策略”与 `tab=account`，修改密码最小长度，取消后比较原值、保存按钮状态与刷新后的页签。
- **密码过期与会话边界。** 在隔离库启用正数密码有效天数后，对密码已过期（含刚过期不足 1 分钟与超过 1 分钟）的已登录子账号触发 `queryLoginUser` 并刷新：页面可展示过期提示，但服务端删除目标会话且响应不写正数 `Max-Age` Cookie，后续业务请求被拒；未过期账号仍按 6h 阈值续期，主账号及关闭过期策略保持原语义。
- **两阶段登录资格校验。** 对启用 MFA 的子账号（含内部账号及允许/禁止本地登录的 OIDC 账号），在密码通过进入 MFA 页后分别使密码过期、禁用本地登录或变更绑定方式再提交正确验证码：密码在首次认证或 MFA 完成任一阶段过期、或等待期间丧失登录方式资格均拒绝签发会话并沿用原国际化错误。密码更新时间为空的历史子账号仅在正数过期策略下于本地登录时回填。会话与 MFA 完整矩阵另见[子账号管理](accounts.md)。

## Gotchas

- 脚本仅改草稿，不更改实际账号密码策略；禁止记录新旧密码、Cookie 或会话令牌。
- 密码过期与时间字段调整须仅作用于独立测试元数据库，完成后恢复原配置。
