# 角色检索与查看

管理员从角色列表搜索、自查内置角色并以只读模式查看权限。

## Sub-features

- `roles-1` 关键词匹配和空结果
- `roles-2` 只读详情及内置角色限制

## How to get to it (user POV)

管理 → 角色 `/#/manager/role` → 查看 `/#/manager/role/:roleId/view`。旧入口 `/#/system/role`、`/#/system/management/accounts/role` 和 `/#/manager/account/role` 应回到列表。

## Driving it with Playwright

Preconditions: 存在初始角色且具有查看按钮所需的管理权限。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" roles`。输入不存在的角色名后点击“查询”，核对 `no-match`。清空查询再点击“查询”，点“查看”，确认角色名不可编辑并记录 `view`。
- **内置角色与自定义角色回显。** 按别名和原始名称分别检索。内置角色隐藏编辑与删除，查看页仅显示“权限配置”（无“资源配置”页签）且勾选框只读；自定义角色查看页同时显示权限与资源树，箭头展开、搜索与“已选”开关可用但勾选框不可点击（资源配置细节见[创建角色与资源配置](role-resources.md)）。
- **自定义角色无国际化别名与删除保护。** 新建不带国际化别名的自定义角色后，在子账号创建/修改弹窗打开角色下拉框：内置角色展示国际化别名，自定义角色展示真实 `roleName`（不显示数字角色 ID，无 `toLowerCase` 或 Vue 更新报错），创建与修改回显一致（另见[子账号管理](accounts.md)）。角色仍绑定子账号时禁止删除。无写权限账号核对只读控件与返回行为。

## Gotchas

- 角色列表可见不保证当前账号拥有“查看”按钮。
- 回车需单测：输入不存在的角色名并按 Enter，若仍显示原列表，记录关键词、行数和快照，再点击“查询”比较（当前输入框发出 `on-enter`，角色页监听 `on-keydown`，按钮结果不能证明回车已生效）。
