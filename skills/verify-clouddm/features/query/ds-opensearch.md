# OpenSearch 实例配置

从自建入口选择 OpenSearch ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-opensearch` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查“OpenSearch 地址”完整 URI 列表输入框、地址说明与后端默认驱动。
- 扩展复测。在 REST 工作台验证独立产品身份、多地址/证书保存重开、REST 拆句/当前请求/模板/补全/格式化、语言服务失效边界、多产品会话隔离、权限/只读/脱敏、跨页导出与 `_routing`、在途取消与聚合完整性标志。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `OpenSearch`，选中“OpenSearch”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `OpenSearch` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `OpenSearch` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-opensearch`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=OpenSearch&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-opensearch-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-opensearch`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（身份、表单与中英文）。**
  - OpenSearch 出现在后端下发非关系型分组（自建/亚马逊云/华为云），全链路使用独立图标与名称、与 Elasticsearch 分开；双地址逗号分隔完整 URI 列表不附加独立端口或在整串末尾拼端口；保存后重开修改超时，未重输密码/证书时不以空值或占位符覆盖原凭据；在 MySQL ↔ OpenSearch ↔ ES 间切换类型不沿用上一产品端口或 SSL。
  - 中英文切换后地址说明、认证、SSL、连接池、超时与客户端语言服务失败提示均跟随当前语言、无裸 key，`OpenSearch` 品牌保持原名。
- **扩展回归（REST 编辑、拆句边界与多产品隔离）。**
  - 隔离索引（含 `中文;GET /other`、`😀` 等文档）双击生成快捷查询及命令模板无 `%%TABLE%%` 残留；多请求含 `# comment; GET /not-a-request` 与字符串内分号/`GET` 时，当前请求框精确包围目标请求且不误拆；补全/校验/格式化绑定当前实例与版本，撤销恢复原文。
  - 空文档、纯注释、缺右括号或断网编辑后无有效服务端拆句范围时，不得降级为 SQL 分号切分或沿用旧范围，执行入口禁用/提示不可执行，恢复网络后重新选中有效请求。
  - 同时打开 ES、OpenSearch、MySQL 页签交替补全/格式化，OpenSearch 不接受 ES 专属能力，迟到格式化响应不覆盖新文本，MySQL 分号回退与 ES 行为不回归；在 `1440×900`、`1024×768`、`390×844` 与 150% 缩放检查图标、长双地址、JSON 与空结果（`match_none` 不残留上次数据）。
- **扩展回归（权限、只读、导出、取消与聚合边界）。**
  - Elasticsearch、OpenSearch、Kafka、Etcd 工作台均**不显示**会话“只读”切换按钮，但数据源只读配置仍拦截写入；脱敏在表格/详情/复制/导出一致，不可靠脱敏请求明确拒绝。
  - 错密码/错 CA/不可达地址连接失败后 loading 结束可重试；在途跨页查询已开始收数后再点“中断”应停止后续页并清理游标（若提示“没有正在进行的查询”后原查询仍执行，记为未覆盖在途取消）。
  - OpenSearch 3.3+ 准备普通 ID 与自定义 `_routing` 两个双分片索引（各 ≥2505 条、含 `9007199254740993` 大整数及第 1000/1001 条同 `_id` 不同分片）：执行 `size:3000` 排序查询并“全部导出”为 JSON 后下载，核对 2505 条完整无漏行、大整数与 Unicode/emoji 保真、含 `_routing` 时不报无法安全合并、自动 PIT 排序值不泄漏。
  - 分别执行 `size:0` 与 `size:1` 聚合：原生响应含 `terminated_early:true` 时须遵循拒绝规则，不得仅凭 HTTP 200 或已有桶判完整成功。

## Gotchas

- OpenSearch 2.19.0 本地单节点直连可增删改查，CloudDM 测试连接曾在约 30 秒后超时。检查 `connect-result`，未连通时工单未执行。
- 前端共享 `es` 编辑器语言 ID 仅用于语法高亮，不得把 OpenSearch 实例改写为 ElasticSearch；2.x 与 3.x 需分别实测记录，互不替代。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 OpenSearch 隔离实例。
