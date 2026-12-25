# AI 引擎配置

管理员检索引擎，打开预设表单并放弃未完成的配置。

## Sub-features

- `ai-engines-1` 引擎检索与分页
- `ai-engines-2` 新增、编辑和取消
- `ai-engines-3` 连接测试与删除

## How to get to it (user POV)

设置 → AI 配置 `/#/settings/ai` → 新增。

## Driving it with Playwright

Preconditions: 有 AI 引擎管理权限和可用提供商。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" ai-engines`。打开新增表单，填入唯一引擎名称，取消并刷新。按名称查询，核对 `list` 和 `discarded` 中不存在新增引擎。
- **扩展复测。** 仅在已批准的测试提供商环境中选择预设，填写模型和地址，保存后重查，再验证编辑、测试连接、失败恢复和删除。

## Gotchas

脚本不提交 API 密钥或调用外部模型。没有引擎管理权限和提供商时记录缺失条件，不把取消草稿计为连接成功。
