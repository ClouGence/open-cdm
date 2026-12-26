# CI/CD 偏好

管理员设置通知语言、工作目录、临时目录和允许失败次数。

## Sub-features

- `preference-cicd-1` 默认值和路径配置
- `preference-cicd-2` 失败次数草稿取消

## How to get to it (user POV)

设置 → 偏好设置 `/#/settings/preferences` → CI/CD。

## Driving it with Playwright

Preconditions: 主账号具备偏好设置读写权限。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" preference-cicd`。核对 `tab=cicd` 和“默认设置”，修改最大失败次数，取消后验证原值、保存按钮禁用，刷新复查页签。
- **扩展复测。** 用专用测试路径保存后重新加载，创建测试发布流核对实际默认值和失败限制。恢复旧值，禁用外部通知。

## Gotchas

仅验证草稿不会证明发布任务实际使用了新配置。
