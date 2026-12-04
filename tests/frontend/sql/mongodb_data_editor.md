# MongoDB 数据编辑验收用例（对标 DataGrip）

## Purpose

验证 MongoDB 数据编辑的 Table / Tree / Text (EJSON) 三视图联动、全量 BSON 类型无损往返、Missing 与 `null` 语义区分、多类型 `_id` 精准定位、MQL 筛选/排序/分页、并发冲突、批量部分失败一致性以及权限/脱敏只读保护。

## Preconditions

- 本地 CloudDM 已启动并部署 `sql-mongodb`、`ds-mongodb`、`cgdm-plugin-sdk`、`cgdm-console` 与前端 Web 包。
- 准备 MongoDB 4.x 与 6.x/7.x 实例，使用 [data-edit-setup.js](../../datasource/mongodb/sql/data-edit-setup.js) 初始化独立测试库 `mongo_data_edit_test`。
- 准备 3 类账号：`rw_full`（读写全权限）、`ro_user`（仅查询）、`masked_user`（敏感字段脱敏）。
- 准备独立 `mongosh` 会话，在每次写入后直接查库核对真实 BSON `$type` 与文档内容。

## Suites

### MDE-SMOKE-01 / 入口、空集合与三视图切换（P0）
- 操作：对象树右键普通集合打开 `Edit Data`，在 Table / Tree / Text 三视图间切换；打开 `edit_empty` 新增一条文档；打开预览弹窗后取消。
- 预期：三视图数据一致无白屏；空集合可正常新增；取消预览后数据库无变更。

### MDE-TABLE-01 / Table 视图平铺编辑（P0）
- 操作：在 `edit_schemaless` 中改值、右键设为 `null`、右键 `Unset Field ($unset)`、为缺失字段赋值、克隆行并新增。
- 预期：克隆自动剥离 `_id`；预览生成最小 `updateOne(..., { "$set": ..., "$unset": ... })` 与 `insertOne(...)`；`mongosh` 回查字段存在性与值完全一致。

### MDE-TREE-01 / Tree 视图深度编辑（P0）
- 操作：切至 Tree 视图展开 `edit_bson_types` 的 `nestedObj` 和 `tagsArr`；新增子字段/数组项、改值、切换 BSON 类型（`String` → `Int64` / `Decimal128` / `Date`）、删除嵌套字段、单文档 Revert。
- 预期：Tree 视图修改后切回 Table / Text 视图立即同步脏标；提交后 `mongosh` 回查 `$type` 与嵌套结构精确无误。

### MDE-TEXT-01 / Text (EJSON) 视图整文档编辑（P0）
- 操作：切至 Text 视图编辑完整 EJSON 文档；输入非法 JSON；尝试修改 `_id`；应用合法修改并保存。
- 预期：非法 JSON 与修改 `_id` 均实时拦截报错；合法整文档修改生成 `replaceOne({ "_id": ... }, <doc>)` 且原 `_id` 不变。

### MDE-BSON-01 / 全量 BSON 类型无损往返（P0）
- 操作：修改 `edit_bson_types` 中的普通字段并保存，检查同文档其余 BSON 类型字段；再逐一修改 `Int64`（`9007199254740993`）、`Decimal128`、`ISODate`、`Binary`、`Regex`、`Timestamp`。
- 预期：未修改字段零类型降级、零精度丢失；修改后字段以目标 BSON 类型准确落库。

### MDE-ID-01 / 多类型 `_id` 精准定位（P0）
- 操作：在 `edit_custom_ids` 中分别修改、回读、删除 `ObjectId`、24 位 hex `String`、`Int32`、`Int64` 和复合对象 `_id` 文档。
- 预期：24 位 hex 字符串 `_id` 与同字符 `ObjectId` 互不混淆，每次操作仅影响 1 条目标文档。

### MDE-QUERY-01 / MQL Filter 与 Sort（P0）
- 操作：在 Filter/Sort 栏输入合法与非法 JSON；右键单元格执行快速过滤；点击表头单列与 Shift 多列排序；点击统计总数。
- 预期：合法 MQL 查询与 `fetchCount` 一致；非法 JSON 标红提示且后端拒绝；右键过滤与表头排序生成合法 MQL JSON。

### MDE-PAGE-01 / 静态分页稳定性（P1）
- 操作：在 `edit_paging`（页大小 5）按 `group` 排序遍历首页、下一页、末页。
- 预期：默认追加 `_id: 1` 决胜排序，跨页无重复或遗漏。

### MDE-BOUNDARY-01 / 特殊集合名与只读对象（P0）
- 操作：打开 `edit_special.name-1` 执行增删改；打开 `edit_view` 与 `edit_capped`。
- 预期：特殊集合名正常转义读写；`edit_view` 与 `edit_capped` 只读，直调写接口同样被拒绝。

### MDE-CONCUR-01 / 并发删除与幂等更新（P0）
- 操作：`mongosh` 删除目标行后在页面提交修改/删除；另对未变更内容执行 `replaceOne`（`matchedCount=1, modifiedCount=0`）。
- 预期：`n=0` 明确报错提示刷新；`matchedCount=1` 幂等更新正常成功。

### MDE-BATCH-01 / 批量部分失败与状态一致（P0）
- 操作：一次暂存 3 条新增，第 2 条与第 1 条 `_id` 冲突（触发 `E11000`），执行批量保存。
- 预期：第 1 条成功、第 2 条失败可改、第 3 条“未执行”；刷新后库内状态与页面一致。

### MDE-SEC-01 / 权限与脱敏保护（P0）
- 操作：用 `ro_user` 尝试写入；用 `masked_user` 打开 `_id` 脱敏集合与普通字段脱敏集合。
- 预期：`ro_user` 无法写入；`_id` 脱敏/截断整页只读；写操作进入审计日志。

### MDE-REPLAY-01 / 预览 MQL 工作台回放（P1）
- 操作：将预览生成的 `insertOne`/`updateOne`/`replaceOne`/`deleteOne` 复制到工作台，替换集合名为 `edit_replay` 执行。
- 预期：语法合法、可直接执行并产生一致结果。
