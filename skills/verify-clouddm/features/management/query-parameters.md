# 旧版查询参数配置

用户按名称查找配置，比较运行值、默认值及草稿。

## Sub-features

- `query-parameters-1` 旧页面参数检索
- `query-parameters-2` 配置生效确认与复查

## How to get to it (user POV)

通过 `/#/system/user/config` 到达修改参数配置页，核对页面是否取得数据源标识。

## Driving it with Playwright

Preconditions: 页面需具备有效的数据源标识且返回参数行。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" query-parameters`。检查参数搜索框和初始清单。核对 `parameters` 中是否存在实际参数行。有数据时输入不匹配的名称，点击“查询”并核对过滤结果为空。
- **扩展复测。** 未编辑时打开“生效配置”，检查没有待生效项并取消。在具备有效实例的测试页比较运行值与默认值，修改草稿后打开“生效配置”确认框并取消，刷新验证未变。

## Gotchas

当前旧路由没有 `:id`，页面读取 `params.id`，未取得正数时不会加载数据。缺行时报告阻塞，不拿空表判通过。
