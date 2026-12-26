# 新建单一发布流

管理员可选择内置或代码仓库来源，配置目标、通知及执行方式。

## Sub-features

- 选择新建类型、必填项检查。
- 内置上下游或 Git 仓库、脚本路径和发布目标。
- 执行与通知配置、创建结果。

## How to get to it (user POV)

进入 `/#/cicd`，点击“新建发布流 → 单一发布流 → 确定”进入 `/#/cicd/create?mode=single`。

## Driving it with Playwright

Preconditions: 具备发布流管理权限。完整配置需专用目标、负责人，Git 模式另需隔离仓库。

- **自动检查。** 执行 `"$S/scripts/verify" "$BUILD" cicd-create`。填写临时名称后选择带 CloudDM 图标的内置来源，检查选中和名称保留。清空名称，点击下一步后要求基本信息区域有表单错误。对照 `mode`、`draft`、`required`。
- **扩展复测。** 指定负责人和隔离测试库（MySQL 实例与库，或 PostgreSQL 实例、库与 Schema）。内置模式核对上级选择与数据库类型锁定，Git 模式核对仓库、分支及脚本路径。关闭通知完成创建后，核对列表、详情与发布目标一致。触发变更、文件导入及级联验证见[发布配置、变更记录和级联进度](./cicd-detail.md)。

## Gotchas

脚本不创建发布流、推送代码或发送通知。触发变更需独立的测试环境。变更与终态回收见[发布配置、变更记录和级联进度](./cicd-detail.md)。
