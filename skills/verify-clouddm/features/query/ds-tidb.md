# TiDB 实例配置

从自建入口选择 TiDB ，检查切换取消后的草稿，再连接真实测试实例。

## Sub-features

- `ds-tidb` 部署方式与产品卡片匹配，配置表单回显，取消切换后保留草稿。
- 手动核对新增页。检查默认端口为 `4000`。驱动选项应与该产品后端返回的默认驱动家族和版本一致。
- 扩展复测。在隔离 SSH 隧道中区分正常转发认证失败、目标端口拒连与策略禁转的握手 0 字节 EOF，验证故障恢复不污染原目标地址及 IPv6 SSH 隧道回填。

## How to get to it (user POV)

进入“实例 → 新增”，选择“自建”，搜索 `TiDB`，选中“TiDB”并确认。

## Driving it with Playwright

Preconditions: 账号有新增权限，当前运行环境已装载并显示 `TiDB` 产品插件。按[连接配置](../../SKILL.md#live-connections)提供 `TiDB` 的真实测试端点和匹配驱动。

- **运行。** `"$S/scripts/verify" "$BUILD" ds-tidb`
- **核验。** 脚本在 `chosen` 记录所选卡片，确认路由为 `/#/datasource/add?dsType=TiDB&deployType=SELF_MAINTENANCE`（参数顺序不限），检查表单产品名与部署类型。填写临时实例名，打开切换弹窗，检查原选择后取消。对照 `draft` 和 `kept` 中的名称。
- **实库连接。** 填写连接信息并点击“测试连接”。核对 `connect-result` 的两层成功判断和 `ds-tidb-connected` 的成功提示。只有表单证据时不能判通过。
- **增删改查与工单。** 按[写入复测](../../SKILL.md#operations)准备隔离环境，运行 `"$S/scripts/verify" "$BUILD" operations ds-tidb`，逐步回读新增、修改、删除和审批执行后的结果。
- **扩展回归（SSH 握手失败诊断与恢复）。** 使用仅监听回环地址的隔离 SSH 服务（支持密码认证与 `direct-tcpip`，可分别允许转发、拒连、策略禁止）与独立测试数据库，驱动使用 `MySQL Connector/J 8.4.0`：
  - **正常转发对照：** SSH 允许转发 + 可用测试库端口 + 不存在的数据库账号点击测试连接 → 应返回数据库认证错误，不出现 `readServerCapabilities` 0 字节 EOF，SSH 服务记录目标通道请求（不保存）。
  - **目标拒绝连接：** SSH 允许转发 + 未监听端口保存隔离实例，进入 `/#/sql` 展开数据源树 → 后端记录 SSH 配置 ID、真实 `targetHost/targetPort`、本地转发端口与 `readServerCapabilities → beforeHandshake` 0 字节 EOF；异常分类为 `ConnectionRefused` / `DS_DISCONNECT_ERROR`，中文“数据库{实例标识}连接失败，请检查连接配置或稍后重试”/英文“Failed to connect to database {实例标识}. Please check the connection settings or try again later.”（不得声称已有连接断开），对象树无虚假库节点且 loading 结束。
  - **SSH 策略禁转：** 独立禁止转发 SSH 服务 + 可用库端口 → SSH 登录与本地转发端口建立成功，通道被拒导致驱动握手首包出现同类 EOF，须结合 SSH 侧日志区分策略禁止与目标拒绝。
  - **故障恢复防地址污染：** 由上述失败实例恢复转发或编辑为可用库地址，测试连接成功保存后展开工作台、读表并在新页签执行 `SELECT 1 AS ssh_repro`（结果 1 行 `1`），刷新后复查一致；核对后端日志每次版本探测与元数据会话的 `targetHost/targetPort` 始终等于真实库地址，不得被上一次本地转发端口覆盖，原始配置不变。
  - **IPv6 目标与 SSH 回填：** 创建/选择隔离 IPv6 SSH 配置核对下拉与列表显示 `[IPv6]:port`；新建 IPv6 库实例启用隧道测试、保存、重开编辑、刷新并执行 `SELECT 1 AS ssh_ipv6_repro`；临时切未监听端口触发失败后恢复重试成功；SSH 主机密钥校验保留，日志 `targetHost/targetPort` 保持原 IPv6 目标（Oracle 路径可用时另核对隧道重写保留 SID/Service/PDB）。测试后清理临时实例、SSH 配置并停用临时 SSH 服务。

## Gotchas

- 缺少真实 TiDB 集群时可用 MySQL 兼容协议验证握手故障，但须单独记录未覆盖 TiDB 集群特有行为；无 IPv6 SSH 可达目标时 IPv6 分支记为阻塞。
- 产品枚举存在不保证卡片在当前部署下可用。缺少此产品时记录阻塞。普通连接检查不保存外部连接。扩展复测需另备获授权的 TiDB 隔离实例。
