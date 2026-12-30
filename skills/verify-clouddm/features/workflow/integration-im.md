# IM 通知配置

管理员添加通知渠道，按展示名称查找并供发布流选择。

## Sub-features

- 新增、提供者切换、名称检索和取消。
- Webhook 验证、编辑、删除、订阅消息。

## How to get to it (user POV)

“集成 → IM 配置”进入 `/#/integrations/im`。新增和编辑页面分别是 `/#/integrations/im/create`、`/#/integrations/im/:imId/edit`。旧地址为 `/#/system/im`。

## Driving it with Playwright

Preconditions: 具备 IM 配置权限并已加载至少一个 IM 提供者，列表不含真实 Webhook。

- **自动检查。** 执行 `"$S/scripts/verify" "$BUILD" integration-im`。从历史地址核对跳转。点新增，使用临时名称，保留 Webhook 和密钥为空。取消并按名称查询，列表应显示“暂无数据”。检查 `redirect`、`draft`、`cancelled`、`absent`。
- **扩展复测。** 经明确授权后才可用测试接收方验证消息。核对接收端记录与测试结果，编辑名称后刷新并核对发布流通知下拉，解除引用后删除本次配置。

## Gotchas

“测试”可能对外发消息。脚本不会点击测试或保存，不捕获已有配置中的地址和密钥。
