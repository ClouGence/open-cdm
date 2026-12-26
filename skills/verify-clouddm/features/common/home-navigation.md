# 首页与路由回退

从首页、未知地址和系统首页进入，确认回退及提示。

## Sub-features

- `home-navigation` 观察前两个地址都显示“返回工作台”并落到 `/#/sql`。进入系统页，关闭“操作提示”后检查提示消失。
- 逐个打开账号、角色、日志、环境、偏好、规则和部署的旧书签，核对跳转后的地址，并逐一检查部署页的 console、cluster、plugins 参数。

## How to get to it (user POV)

依次访问 `/#/`、`/#/codex-unknown-route` 和 `/#/system`。按[地图](../README.md)中本条目的兼容路径分别打开旧书签。

## Driving it with Playwright

Preconditions: 默认首页是 SQL，主账号有查询权限。

- **执行。** 运行 `"$S/scripts/verify" "$BUILD" home-navigation`。核对 `home-navigation-` 开头的截图与 ARIA 快照，按上述动作逐项检查结果。核对步骤日志中每次 open 后的 bookmark 记录和目标路由。
- **顶部系统操作区与旧消息中心移除。** 在 `1440×900`、`1024×768`、`390×844` 下检查非 SQL 工作台页右上角：不展示旧消息中心图标、红点、下拉列表或“消息中心”文案，页面不请求旧 `consolejob` 接口；文档、联系我们、语言切换与用户菜单均可见、可展开关闭且互不重叠。
- **已删除路由回退。** 分别访问旧路由 `/#/system/info_center` 与 `/#/system/console_job/1`，均不渲染已删除页面并回落到 `/#/sql`；刷新回落后页面仍为正常工作台且无新增应用 Console 错误。

## Gotchas

登录权限影响首页，不能把重新登录或加载动画当成到达。路由切换、前进后退与刷新后应仅保留单一主工作区滚动上下文及正确的展开分组/选中菜单状态。
