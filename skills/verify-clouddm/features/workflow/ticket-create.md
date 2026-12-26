# 创建 SQL 工单与校验

申请人选定环境和数据库，填写 SQL、标题及需求描述，查看校验结果并提交。

## Sub-features

- 类型选择、单一实例下拉按环境分组、必填校验与环境接口降级。
- 业务 SQL 编辑（无回滚 SQL 字段）、规则校验弹窗、MySQL `USING BTREE` 审核。
- SQL 工作台表列表/数据源树右键菜单与表结构编辑页提单。

## How to get to it (user POV)

从 `/#/ticket` 点击“提交工单”，选择“SQL 工单”并确认进入 `/#/ticket_create`。也可从 `/#/sql` 数据查询的表对象列表右键、数据源树右键或表结构编辑页提交。权限申请通过子账号的“权限工单”进入 `/#/system/permission?type=apply`。

## Driving it with Playwright

Preconditions: 需要申请权限。完整提交需专用 MySQL、已启用工单的环境和内置审批配置；SQL 工作台提单需仅具测试数据源查询类权限的只读子账号（有执行权限账号预览底部显示“立即执行”而非“提交工单”）。

- **自动检查。** 执行 `"$S/scripts/verify" "$BUILD" ticket-create`。从列表选择 SQL 工单，填写 `codex_ticket_` 标题和需求描述，不选实例点击“校验并提交”。对比 `draft` 与 `required`，实例框应报错，标题与需求描述均应保留。
- **数据源分组、环境降级与表单契约（扩展）。**
  - 保留单个数据源实例下拉框（无独立环境步骤），按环境名称分组且空环境不显示；搜索后仅显匹配实例及所属分组，选实例后加载库列表。页面仅显示业务 SQL 编辑器（占满可用高度、无多余留白或分隔条），不显示“填写回滚 SQL”选项/编辑器，提交请求不含 `rollBackSql`。
  - 环境降级：`/api/entry/dsenv/list` 返回 500（`/api/entry/approval/listDsInsLevels` 正常）时报统一错误但所有实例平铺可选可搜；环境列表缺某个所属环境时仅该环境实例平铺回退不重复；恢复刷新后恢复分组。
- **规则校验弹窗与 MySQL 索引审核（扩展）。**
  - 规则命中弹窗：居中“规则校验失败”弹窗复用查询侧“等级 / 名称 / 违规提示 / 行号”表（不支持行号的数据源隐藏行号列）；仅阻断与建议并存时显示“仅显示严重”筛选；多条长结果仅表格区纵滚，关闭不建单且编辑器保持全高（下方无结果面板/拖拽条）；阻断仅“关闭”，仅建议提供“继续提交”和“关闭”。
  - `USING BTREE` 审核：在隔离 MySQL 环境启用可命中测试 SQL 的安全规范，提交 3 条 `ALTER TABLE ... ADD INDEX ... USING BTREE;` 不出现 `IndexTypeContext: USING BTREE` 解析失败，工单分析显示 3 条 SQL、3 个索引 CREATE 和 3 个表 ALTER。
- **SQL 工作台多入口提单（扩展）。**
  - 只读子账号在 `/#/sql` 分别从表对象列表右键（删除表/清空/重命名生成 SQL）、数据源树右键库变更菜单、表结构编辑页修改后点击“提交工单”；另以有执行权限账号核对预览窗仅显示“立即执行”和“关闭”（切勿点击“立即执行”）。
  - 提交契约：`POST /api/entry/approval/create` 请求体须包含 `dbLevels`、`contentType: "INLINE"`、`rawSql`、`description`、`ticketTitle`、`force: true`（防缺失报 `contentType is null`）；成功后关闭提交与预览弹窗，提示“提交成功”并带“点击跳转至工单”按钮（进入 `/#/ticket/:id`，不点击约 8 秒后消失）。
  - 校验、防重与拒绝：标题/描述任一为空点“确定”分别提示“标题不能为空”/“需求描述不能为空”，不发请求、无未捕获 Promise 异常且按钮不停在 loading；快速连点“确定”仅发 1 次请求建 1 张工单；数据源被删触发 `DS_NOT_EXIST_ERROR`（`success: false`）时只弹 1 个错误提示显示 `msg`（空时“系统异常”），不叠全局弹窗、不关窗口、保留输入并解除 loading。

## Gotchas

主账号不能发起权限申请。自动路径不强制提交，不验证创建成功。工作台提单若看到“立即执行”严禁点击；扩展用例仅关闭本轮未完成工单。附件上传见[上传和预览 SQL 附件](./ticket-upload.md)，工单流转与详情见[工单详情、审批与执行](./ticket-detail.md)。
