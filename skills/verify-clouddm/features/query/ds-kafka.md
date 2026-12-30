# Kafka 实例配置

从自建入口选择 Kafka ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-kafka` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查“Bootstrap Brokers”必填和 SASL 认证机制的默认值 PLAIN。驱动选项应与该产品后端返回的默认驱动家族和版本一致。
- 扩展复测。验证无 Schema 的 Topic 浏览与详情、动态分区刷新、快捷命令/模板/补全、Topic 与实例管理权限边界（含正则批量删拒绝）。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `Kafka`，选中“Kafka”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `Kafka` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `Kafka` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-kafka`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=Kafka&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-kafka-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-kafka`，追加消息、消费、工单写入和清理主题，单条记录改删不适用。
- **扩展回归（无 Schema 列表、详情与刷新恢复）。** 准备含点号（如 `<前缀>.orders`，>=2 分区）和长名称的隔离 Topic：双击实例仅展示 Topics，不出现 Consumer Groups/Catalog/Schema 分类或 Schema 切换框；展开详情核对 ID、内部标记、分区数及 leader/replicas/ISR，关闭重开与刷新仍对应正确 Topic。增加分区后右键刷新对象更新分区数；快刷并切另一实例时旧响应不覆盖新实例；空实例显空列表，不可连接实例报错并结束加载、恢复可重试；桌面/窄屏下长名称省略/悬停可读且不遮挡编辑器。查询页签不显示会话“只读”切换按钮（见[OpenSearch 实例配置](ds-opensearch.md)）。
- **扩展回归（快捷命令、模板与语言服务）。** 双击点号 Topic 生成含确切 Topic 与 `--from-beginning --max-messages 10` 的快捷命令；右键“命令模板”包含 list、describe、消费及默认注释的发送/创建/删除示例（发送含确切点号 Topic，describe/delete 用字面量正则，模板仅填入编辑器不自动执行）。输入 `kafka-console-` 补全 `kafka-console-producer`，输入 `--` 补全 `--topic`/`--value`/`--key`/`--partition`/`--help`，`--partition=` 补全分区号如 `--partition=0`；检查中英文 `kafka-console-producer.sh --help`（含审计说明）与“语句示例”；执行 `kafka-consumer-groups --list` 报语法错误，`kafka-console-consumer --topic <Topic> --group g` 语法有效但仅读取账号因无实例管理权限被拒绝。
- **扩展回归（Topic 与实例管理权限边界）。** 对比实例读取、仅单 Topic 读取/管理、仅实例管理三类账号：单 Topic 账号仅见获准 Topic `a`（`b` 的详情/模板/消费均拒）；执行同时匹配两者的正则删除 `kafka-topics --delete --topic '<前缀>_[ab]'` 整条拒绝、`a`/`b` 均保留；Topic 管理不可创建 Topic，实例管理可创建但不隐含读取权限，审计记录实际 Topic 路径。

## Gotchas

- 消息不可原地修改。此插件没有单条消息删除命令。只测试新建主题、生产、消费、工单追加和删除本轮主题。
- 仅在隔离环境对可丢弃对象验证正则删除拒绝，测试后核对并清理临时 Topic。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 Kafka 隔离实例。
