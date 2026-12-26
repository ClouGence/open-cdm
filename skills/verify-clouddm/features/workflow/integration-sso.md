# 单点登录提供者

管理员选择身份提供者和角色映射，在保留本地管理员登录的前提下管理 SSO。

## Sub-features

- LDAP、AD、OIDC、钉钉、飞书、企业微信表单切换。
- 旧地址、取消、新增、编辑、角色映射及删除。

## How to get to it (user POV)

“集成 → SSO”打开 `/#/integrations/sso`。新增进入 `/#/integrations/sso/create`，配置已有项进入 `/#/integrations/sso/:type/edit`。历史地址为 `/#/system/sso`。

## Driving it with Playwright

Preconditions: 有系统配置读写权限的主账号，六个提供者均未配置。

- **自动检查。** 执行 `"$S/scripts/verify" "$BUILD" integration-sso`。检查历史链接跳转，新增后依次选择六种提供者。每次检查卡片选中、对应主机或标识字段和密码输入框，记录各类型截图，取消回到输入名称查找的列表。
- **扩展复测。** 在独立身份服务和测试租户上逐项验证角色映射，配置保存后刷新、用新浏览器会话从登录入口完成认证，核对账号和角色。测试结束仅移除本轮提供者。

## Gotchas

脚本不保存身份配置、不访问第三方。已配置项禁用时应另开空实例，不能删除原有配置来满足前提。
