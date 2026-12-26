# MongoDB 实例配置

从自建入口选择 MongoDB ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-mongodb` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口为 `27017`。驱动选项应与该产品后端返回的默认驱动家族和版本一致。
- 扩展复测。在隔离集合验证 Table/Tree/Text (EJSON) 三视图编辑、全量 BSON 无损往返、Missing vs `null`、多类型 `_id` 定位、MQL 筛选/排序/分页、并发与批量部分失败及权限/脱敏只读保护。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `MongoDB`，选中“MongoDB”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `MongoDB` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `MongoDB` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-mongodb`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=MongoDB&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-mongodb-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-mongodb`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（三视图与全量 BSON 往返）。** 在隔离库（建议覆盖 MongoDB 4.x 与 6.x/7.x，每次写入后用独立 `mongosh` 查 `$type` 与文档内容）右键集合“编辑数据”：
  - **入口与三视图：** Table/Tree/Text (EJSON) 切换数据一致无白屏；空集合可新增，取消预览不写库。Table 视图改值、右键设为 `null`、右键 `Unset Field ($unset)`、为缺失字段赋值、克隆行自动剥离 `_id`，预览生成最小 `updateOne(..., {"$set":..., "$unset":...})` 与 `insertOne(...)`。
  - **Tree 与 Text：** Tree 视图展开嵌套对象/数组，增删子字段与数组项、改值、切换 BSON 类型（`String` → `Int64`/`Decimal128`/`Date`）、单文档 Revert，切回 Table/Text 同步脏标；Text 视图输入非法 JSON 或修改 `_id` 实时报错拦截，合法修改生成 `replaceOne({"_id":...}, <doc>)` 且原 `_id` 不变。
  - **BSON 与多类型 `_id`：** 修改普通字段后同文档未改 BSON 字段零降级/零丢精度；逐一修改 `Int64`（`9007199254740993`）、`Decimal128`、`ISODate`、`Binary`、`Regex`、`Timestamp` 按目标类型落库；分别改删 `ObjectId`、24 位 hex `String`、`Int32`、`Int64` 和复合对象 `_id`，24 位 hex 字符串与同字符 `ObjectId` 不混淆，每次仅影响 1 条。
- **扩展回归（MQL 查询、分页、并发、批量与权限）。**
  - Filter/Sort 合法 JSON 与 `fetchCount` 一致，非法 JSON 标红且后端拒绝；右键单元格快速过滤、表头单列与 Shift 多列排序生成合法 MQL；静态分页（如页大小 5）默认追加 `_id: 1` 决胜排序，跨页无重复遗漏。
  - 含点/连字符特殊集合名（如 `edit_special.name-1`）正常转义读写；视图与 capped 集合只读（直调写接口同样拒绝）。
  - 另一会话先删文档再提交更新/删除，`n=0` 报错提示刷新；无变更 `replaceOne`（`matchedCount=1, modifiedCount=0`）幂等成功；批量 3 条新增第 2 条 `_id` 冲突（`E11000`）时第 1 条成功、第 2 条失败可改、第 3 条“未执行”且刷新一致；将预览 `insertOne`/`updateOne`/`replaceOne`/`deleteOne` 复制到工作台改目标集合回放可执行。
  - 仅查询账号不可写入；`_id` 脱敏/截断集合整页只读；写入进入审计日志。通用数据编辑器回归另见[表数据编辑器](sql-data.md)。

## Gotchas

- 工作台库名写入 `namespace`。若连接页没有 Catalog 输入框，勿使用连接表单的 `database` 字段。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 MongoDB 隔离实例。
