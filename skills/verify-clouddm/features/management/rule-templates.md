# 规则模版

管理员比较查询和脱敏模版，查看、编写和应用规则。

## Sub-features

- `rule-templates-1` 切换规则类型与核对表头
- `rule-templates-2` 创建草稿和查看只读详情
- `rule-templates-3` 应用模版与自定义规则维护

## How to get to it (user POV)

数据访问 → 安全规则 → 规则模版 `/#/data-access/rules?tab=template`，由此进入 `/#/data-access/rules/create`、`/#/data-access/rules/detail/:id`。旧入口 `/#/dmrulelist`、`/#/dmrule/create`、`/#/dmrule/detail/:id` 及其 `/system` 前缀版本。

## Driving it with Playwright

Preconditions: 有模版管理权限、可查看的脱敏模版。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" rule-templates`。检查查询“违规提示”与脱敏“规则描述”表头，点新建，确认类型参数 `SENSITIVE`。返回列表后进详情并核对输入框只读。
- **违规提示表头与语义隔离。**
  - 查询规则库、安全规范详情页及 SQL 工作台“规则校验失败”弹窗的 `ruleDesc` 列统一显示中文“违规提示”、英文 `Violation message`；脱敏规则列表与规则编辑表单必须继续显示“规则描述”，防止全局替换导致语义串位。
  - 快速连续来回切换查询/脱敏分类、分页、刷新及切换中英文重新进入后，表头始终与当前规则类型匹配，无错位或 Console 报错；`1440×900` 与 `1024×768` 下表头无重叠。
  - 在 `/#/sql` 执行只读违规 `SELECT` 并点击“查看详情”：URL 保持 `/#/sql`，居中弹出“规则校验失败”弹窗，展示等级、规则名称、“违规提示”（具体原因）与行号，关闭后停留在 SQL 工作台且保留执行信息。
- **模版应用预检查、只读与权限。** 在隔离环境创建自定义模版，应用时仅勾选被隔离空环境引用的测试安全规则集，关闭多选下拉确认唯一选项后触发预检查：弹窗仅列出该隔离环境且说明使用白色自适应浮层，取消两层弹窗后不执行强制应用、原启用状态不变（冲突浮层与视口断言见[安全规则清单与详情](security-specs.md)）。无安全规则权限账号隐藏入口且直达路由被拒；只读账号访问 `?type=create` 不打开写入表单。

## Gotchas

- 内置模版的编辑和删除应受限；未保存的草稿不代表规则已经生效。
- 验证 SQL 违规弹窗须使用只读 `SELECT` 命中已启用隔离规范，不得修改共享环境规范。
