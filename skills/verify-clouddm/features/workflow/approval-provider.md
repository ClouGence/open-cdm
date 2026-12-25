# 第三方审批配置

管理员可为钉钉、飞书和微信审批设置各自的应用字段，显式测试连接。

## Sub-features

- 切换提供者、必需字段、密码留空保留与取消。
- 插件 SDK 打包校验、显式连接测试、失败恢复、模板更新、编辑、关联和删除。

## How to get to it (user POV)

“集成 → 审批配置 → 审批引擎”打开 `/#/integrations/approval`，新增进入 `/#/integrations/approval/create`，已配置项进入 `/#/integrations/approval/:type/edit`。

## Driving it with Playwright

Preconditions: 具备配置读写权限，三家提供者尚未添加。真实连接需要相应插件、SDK 和已授权测试租户。

- **自动检查。** 执行 `"$S/scripts/verify" "$BUILD" approval-provider`。新增后依次点击“钉钉审批”“飞书审批”“微信审批”，分别检查 App Key、App ID、企业 ID 与密码输入框，确认“测试连接”可见。保存每次切换的证据，取消回列表。
- **插件依赖与表单契约。**
  - 本地重复执行三类插件 `local` 部署后，运行目录包须保留完整 SDK（企业微信 `ContentDataValue`、钉钉 `DingTalkClient`、飞书 SDK `OkHttpClient`），重启后无加载失败、`ClassNotFoundException` 或 `NoClassDefFoundError`；三提供者图标正常，已配置项仅可编辑不可重复新增。
  - 配置只读取 `configValue`：编辑时非密码字段回显、密码脱敏且留空沿用已保存凭证；所有类型均无启用开关（保存即生效，不受遗留启用字段影响），保留帮助入口；新增页脚“取消/添加”、编辑页脚“取消/保存”居中，窄屏无遮挡或双页脚。
- **显式连接测试与失败恢复。**
  - 服务启动、打开页面、保存配置与取消均不自动鉴权、不建立第三方事件长连接（仅实际创建审批实例时建连）。
  - 空表单点“测试连接”仅触发本地必填校验；填无效测试凭据点击仅校验当前表单，不保存、不启用服务、不建长连，失败明确报错并解除 loading 且无后台重试；列表单行测连仅该行 loading（防同提供者重复请求），其他行仍可操作，结束后恢复按钮。
  - 经授权在隔离租户另验真实连接、保存重开、模板刷新与环境绑定，解除绑定后清理；通用样式与接口权限（`testConnection` 需 `RDP_PRI_USER_KV_CONF_W`）见[内置审批引擎与流程编排](./approval-engine.md)。

## Gotchas

脚本不点击连接测试、不保存、不发起外部审批。无效占位凭据的失败恢复不能替代真实应用鉴权，连接成功也不能证明回调、审批通过或自动执行。环境绑定与通用约束见[内置审批引擎与流程编排](./approval-engine.md)。
