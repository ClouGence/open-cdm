# Elasticsearch 实例配置

从自建入口选择 Elasticsearch ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-elasticsearch` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查“ES 地址”输入框和地址说明。驱动选项应与该产品后端返回的默认驱动家族和版本一致。
- 扩展复测。选择测试索引，按 REST 请求边界执行只读搜索，核对命中记录与结果字段。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `ElasticSearch`，选中“Elasticsearch”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `ElasticSearch` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `ElasticSearch` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-elasticsearch`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=ElasticSearch&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-elasticsearch-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-elasticsearch`，逐步回读新增、修改、删除和审批执行后的结果。

## Gotchas

ElasticSearch 8.17.0 的工作台增删改查通过后，工单仍可能在确认执行后进入 `EXEC_FAIL`。本次服务日志出现 `ES_RESOURCE_SCOPE_MISMATCH`。需核对执行任务及写入结果。

产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 Elasticsearch 隔离实例。
