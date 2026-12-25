# 工作台布局、加载与刷新

收起、恢复并刷新数据源树。

## Sub-features

- `sql-workspace` 收起、展开与刷新数据源树，检查加载状态。
- 扩展复测。使用本地慢响应与故障代理验证首次分区骨架加载、刷新保留已有列表、深浅主题局部 loading 遮罩、空态与侧栏收起偏好、执行中工具栏尺寸稳定与中断确认、503 失败恢复及窄屏/减少动态效果。

## How to get to it (user POV)

进入 `/#/sql`，操作左侧数据源侧边栏。

## Driving it with Playwright

Preconditions: 当前账号可进入 SQL 工作台。

- **运行。** `"$S/scripts/verify" "$BUILD" sql-workspace`
- **核验。** 脚本点击“收起数据源侧边栏”并截图 `hidden`，再展开、刷新，等待树退出忙碌状态，保留 `refreshed`。
- **扩展回归（慢响应与故障代理）。** 通过 [loading-proxy](../../scripts/loading-proxy) 配合临时 JSON 配置（`delays` 支持 `/api/entry/browse/listLevels`、`/api/entry/query/fetchDsStatusConf`、`/api/entry/browse/listLeaf`、`/api/entry/asynctask/dockTask/listDockTask` 毫秒延迟，`failRoot: true` 让 `browse/listLevels` 返回 HTTP 503；正常模式 `{}`），并将前端代理指向本地监听端口（测完恢复 `{}` 并关闭代理与临时 JSON）：
  - **首次分区骨架：** 刷新或进入 `/#/sql`（已有草稿、侧栏展开），首帧数据源栏即占 `250px`（收起态除外）、对象栏 `260px`（窄屏按最小宽度收缩）、编辑器默认高 `250px` 与骨架一致；页签和编辑器先恢复，恢复前不闪 SQL 空态，未完成前不显“暂无数据”或数量 0；Monaco 就绪前不可触发执行；数据到达仅更新对应区且骨架全消，原页签与草稿保留不自动执行；`listDockTask` 慢响应（如 30s）不阻塞工作台恢复。
  - **刷新保留列表与深色遮罩：** 延迟列表刷新期间已有数据源/对象列表保持可见，数据源刷新按钮禁重提、对象列表显局部进度（已确认空列表刷新保留空态，不重新画骨架行）；深色模式下遮罩使用页面主题背景、转圈为主题前景色、表名清晰可辨，不闪现亮灰/白色块（覆盖 `1440×900`/`1024×768`/`390×844` 及数据源选择弹窗取消/重连）。
  - **空态、收起、视口与减少动态效果：** 真实空 schema 仅在加载完成后显示空态；收起侧栏后刷新不被骨架重新展开；明暗主题、中英文及三视口下骨架无额外线框/卡片/溢出；开启 `prefers-reduced-motion` 后脉动与淡入动画停止且数据正常显示。
  - **失败与生命周期：** 启用 `failRoot: true` 刷新保留已有列表、统一报错且退出禁用/loading，首次加载失败亦不永久滞留骨架，恢复 `{}` 重试恢复；加载中离开返回或快切页签/对象类型，旧响应不提前结束当前加载或留下关不掉的骨架。
- **扩展回归（执行中工具栏尺寸稳定与中断确认）。** 在隔离 PostgreSQL/CockroachDB 页签执行 `SELECT pg_sleep(3);`，深浅主题下核对执行与中断按钮使用固定 `14px` 图标槽原位替换加载动画，按钮宽高、后续控件横坐标及编辑区边界不变；点击中断弹出统一 `CCModal`（标题“操作确认”），取消不发中断、确认才中断。数据源分类筛选与快捷查询见[对象树与元数据](sql-objects.md)，连接状态操作见[工作台连接与会话恢复](sql-connection.md)。

## Gotchas

- 无数据时可能自动折叠。普通刷新不能替代慢响应、断网或后台重启复测。
- 使用 [loading-proxy](../../scripts/loading-proxy) 时仅监听回环地址且不把临时 JSON 模式文件加入仓库，验证后务必还原前端 `CLOUDDM_BACKEND_URL` 并停止代理进程。
