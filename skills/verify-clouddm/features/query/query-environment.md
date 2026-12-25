# 环境管理与策略绑定

新建环境，通过环境名称查询已保存记录。

## Sub-features

- `query-environment` 旧入口跳转、创建环境、刷新和精确名称回查。
- 扩展复测。编辑备注并悬停复查。为测试环境配置、停用安全规则，分别设置 SQL、变更、授权工单模板和执行策略，刷新核对独立回显，最后解除绑定后删除临时环境。

## How to get to it (user POV)

从“环境”进入 `/#/env`。旧入口 `/#/system/env` 应重定向到同一页面。

## Driving it with Playwright

Preconditions: 本轮管理员具有环境管理权限。

- **运行。** `"$S/scripts/verify" "$BUILD" query-environment`
- **核验。** 脚本在“新建环境”中输入独立环境名，点击“添加”并刷新，回车搜索同名记录，对照 `draft` 与 `persisted`。

## Gotchas

不要变更内置环境和共享审批模板。脚本只创建临时环境，整库随运行结束回收。
