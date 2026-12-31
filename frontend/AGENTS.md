# CloudDM 前端工作约定

遵守[仓库通用规则](../AGENTS.md)。下列命令在 `frontend/` 执行，最终 Web 构建从仓库根目录执行。使用 npm 和现有锁文件，未经确认不更换 UI 框架、状态管理或构建工具。

## UI 改动前必读

- 新增或改版任何用户可见 UI 前，先读[布局规范](skill/ui-layout-consistency/SKILL.md)和 [DESIGN.md](DESIGN.md)。冲突时布局规范优先，包括近黑主按钮。勿照搬旧页面或组件库默认样式。无法满足时停止改动，说明违反项，不强行提交。
- 优先复用现有布局、组件和 Less 主题变量，保持明暗主题语义一致。仅在交互或可访问性需要时新增组件。同一区域避免混用组件库。
- 样式改动检查手机和桌面宽度下的溢出、遮挡和布局跳动。窄屏优先减列，宽表在表格内横向滚动。主按钮触控区至少 48×48px，输入框高 44px。
- 可编辑、只读及 Diff SQL 编辑器共用 [SQL_EDITOR_TYPOGRAPHY](src/components/editor/sqlEditorTypography.js)。仅 SQL 工作台允许用户调整字号。非 SQL 编辑器沿用各自规范。

## 页面与接口

- 新页面按业务放入 `src/views/`。对照后端权限码核对路由 `meta.requiredAuth`、[侧栏过滤](src/utils/buildSidebarMenu.js)和按钮权限，分别验证直接访问与界面入口。
- 新接口在 [HTTP API](src/services/http/api/index.js) 按模块注册。请求路径和错误处理遵循 [request.js](src/services/http/request.js)，复用 `formatError` 和错误队列，避免页面重复弹窗。
- 页面状态留在组件内，共享状态用 Vuex，跨组件通知复用 `eventBus`。WebSocket 复用 [socket.js](src/services/socket.js)。查询、导出和异步任务处理好加载、取消、重连、失败恢复和卸载清理，防止旧响应覆盖新状态。大列表分页或虚拟滚动，避免阻塞主线程。

## 文案与验证

- 路由标题、表头、按钮、提示和错误等展示文案统一走 [i18n](src/locales/)。前端改动运行 `npm run lint`、`npm run check-i18n` 和相关 `npm run test:unit`。改源码后按[根目录验收要求](../AGENTS.md#验收)完成 `cd package && ./all_build.sh web`。
- `check-i18n` 只扫描暂存文件中的中文。改翻译时，在提交前用以下命令检查相对 HEAD 新增的双语缺项。

```bash
node <<'JS'
const {execFileSync} = require('node:child_process')
function keys(obj, path = []) {
  if (typeof obj !== 'object' || obj === null) return [JSON.stringify(path)]
  return Object.entries(obj).flatMap(([k, v]) => keys(v, [...path, k]))
}
const files = ['zh', 'en'].map(lang => './src/locales/' + lang + '.json')
const old = files.map(f => new Set(keys(JSON.parse(execFileSync('git', ['show', 'HEAD:' + f])))))
const now = files.map(f => new Set(keys(require(f))))
for (const i of [0, 1]) for (const key of now[i]) {
  if (!now[1-i].has(key) && (!old[i].has(key) || old[1-i].has(key))) {
    console.error('请补齐', files[1-i], key)
    process.exitCode = 1
  }
}
JS
```

## Web 端到端验证与维护

- 前端与 Web 测试用例统一维护在 [verify-clouddm](../skills/verify-clouddm/SKILL.md)（功能地图见 [features/README.md](../skills/verify-clouddm/features/README.md)），不再在 `tests/` 下维护独立前端用例文档。
- 用户可见行为、交互、布局、路由、权限、表单、状态流、文件处理或接口契约变化时，先查功能地图并按 `verify-clouddm` 在隔离实例运行受影响场景与扩展复测；仅浏览页面、跑静态检查、单测或构建不能替代端到端验收。
- 禁止读取或记录 Cookie、浏览器存储、密码、Token 等认证数据；禁止在生产环境执行写入、上传、并发或极限测试；使用本轮唯一标识造数并在结束后清理。
- 新增或变更路由、侧栏、数据源或交互断言时，按 `$maintain-verification-skill` 同步更新 `skills/verify-clouddm/features/` 与 `scenarios/`，运行 `skills/verify-clouddm/scripts/catalog --write` 与 `skills/verify-clouddm/scripts/catalog` 校验索引、覆盖率和相对链接，并实跑验证。只做静态检查、单测或构建时无需新增场景。
- 缺少环境、权限、商业插件或外部依赖时，在回复中如实标明 `BLOCKED`、原因与覆盖缺口，不得报通过。
