# 字段说明浮层

展开并收起 Kafka 连接参数说明。

## Sub-features

- `field-help` 点击“Bootstrap Brokers 说明”，检查可见非空说明且无复制操作，点击面包屑关闭。

## How to get to it (user POV)

实例 → 新增数据源 → Kafka，或 `/#/datasource/add?dsType=Kafka`。

## Driving it with Playwright

Preconditions: Kafka 插件已加载，不需要可用 Kafka 服务器。

- **执行。** 运行 `"$S/scripts/verify" "$BUILD" field-help`。核对 `field-help-` 开头的截图与 ARIA 快照，按上述动作逐项检查结果。
- **覆盖入口与自然尺寸。** 同样验证 `ElasticSearch` 字段说明、实例参数说明、SQL 视图属性（MySQL `sys` 视图 `version` 右键 `Property`，表对象无此入口，表头随语言变化）、实例列表 `/#/datasource` 名称悬浮（显示对应行完整数据源 ID，名称下方不再常驻 ID，保留编辑入口，无描述但有 ID 仍可查看且不同行不串行）、环境 `/#/env` 描述、审批团队 `/#/integrations/approval` 与日志 `DmTable` 截断 `tooltip` 及工单详情目标数据库路径（复用 `description-popup`）。浮层无固定 `320px` 宽或 `240px` 高上限，无内部横纵滚动条，无复制按钮及占位留白，最大宽 `<= min(560px, 视口 - 32px)`。
- **文本边界与全局 hover 外观。** 短文本不残留上次长文本宽高；HTML 列表/链接、多行、Unicode 与连续无空格 JSON 文本折行完整不裁切；移入浮层保持可见且可选中文字；未截断单元格及空描述不弹出空浮层（日志显式最大宽生效但不强占短文本）。所有 View UI Tooltip/Poptip（发布流名、日志 UID/备注）与 Ant Tooltip/Popover（环境已配置状态）跟随浅色（白底深字）与深色（暗底亮字，内层无黑字）主题，四方向箭头颜色与背景一致（深色无白箭头）。
- **生命周期、响应式与只读权限。** 直接深链接进入（不先访问工单页）、整页刷新、快速切换记录和切页后样式一致、无旧浮层残留或 Console 错误；在 `1440×900`、`1024×768`、`390×844` 下不超出视口；只读账号可查看选择文字但不能借浮层获得编辑、复制配置或保存入口。

## Gotchas

本项只打开表单，不提交或修改共享配置。安全规则冲突弹窗及超长边界仅在隔离环境按对应流程构造；缺少旧参数入口或只读账号时记录覆盖缺口，不用样式检查冒充真实业务验证。
