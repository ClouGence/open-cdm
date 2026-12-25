# Halo 实例配置

从自建入口选择 Halo ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-halo` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口 `1921`、默认库 `halo0root`（非必填）、安全类型、SSL 模式及当前后端返回的默认驱动家族和版本。
- 扩展复测。核对图标非默认占位、视口无溢出及路由前进后退不残留上次选择。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `Halo`，选中“Halo”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `Halo` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `Halo` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-halo`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=Halo&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-halo-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-halo`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（新增默认值与生命周期）。** 类型选择弹窗中 `Halo` 图标可见且非空白/通用默认图标；新增页核对端口默认 `1921`、“默认数据库”预填 `halo0root` 且非必填、安全类型可选“无 / 仅用户名 / 用户名密码”、SSL 模式可选 `TRUST` / `CA` / `CLIENT_CERT`、存在 SSH 与事务选项；在 `1440×900` 与 `1024×768` 下表单无遮挡溢出、Console 无报错。直接访问 `/#/datasource/add?dsType=Halo` 后浏览器后退再前进，类型仍为 Halo 且端口保持 `1921`。通用默认驱动与连接测试回归见[实例列表与类型筛选](instance-catalog.md)和[按实例测试连接](instance-test.md)。

## Gotchas

- 当前 `HaloDsPlugin` 绑定 PostgreSQL JDBC，与早期要求手工放置 `Halo JDBC Driver 1.8`（`Halojdbc-1.8.jar`）的驱动约定存在差异，复测时以当前运行后端实际返回的默认驱动为准并单列记录差异。
- 缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 Halo 隔离实例。
