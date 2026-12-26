# Git Ops 配置

管理员连接代码仓库并在发布流中选择对应服务。

## Sub-features

- 名称搜索、新增草稿、取消和旧地址跳转。
- 提供者、服务地址、连接测试、编辑、引用与删除。

## How to get to it (user POV)

“集成 → Git Ops”进入 `/#/integrations/git`，点击新增进入 `/#/integrations/git/create`，已有项点编辑进入 `/#/integrations/git/:scmId/edit`。历史地址 `/#/system/devops`。

## Driving it with Playwright

Preconditions: 有 Git Ops 菜单权限，至少加载一个 Git 提供者，使用本轮空配置。

- **自动检查。** 执行 `"$S/scripts/verify" "$BUILD" integration-git`。验证历史地址转到当前列表，新增并填写唯一名称，不填凭据。取消后按该名称查询，核对空态和未出现草稿。检查 `redirect`、`draft`、`cancelled`、`absent`。
- **扩展复测。** 在获准的隔离仓库核对自定义地址和 GitLab 根路径提示，按测试、添加、编辑分别检查连接状态、名称回显及发布流来源选项。仅删除未被引用的本轮配置。

## Gotchas

脚本不测试连接、不保存或推送。没有提供者时受阻。外部凭据及服务地址不得写入证据。
