---
name: verify-clouddm
description: 在隔离的 CloudDM Alone 中用 Playwright 复现和验证 Web 用户操作。适用于初始化、登录和个人资料、各类数据源、SQL 查询、工单和数据回滚、CI/CD、集成、权限、安全规则、部署及系统设置的功能复测。
---

# CloudDM Web 验证

本技能是仓库唯一的 CloudDM Web 端到端验证与前端功能用例维护入口。先读[功能地图](features/README.md)和目标条目，从 `open-cdm` 仓库根目录运行命令。自动检查的范围以条目中具体断言为准，按需补充各条目中的扩展复测。地图包括依赖商业插件、已授权外部服务和已有业务数据的路径，空库无法满足时会明确报告阻塞。前端或用户可见行为变更后，按 `$maintain-verification-skill` 同步更新对应功能条目、场景脚本并执行验证。

## Launch

需要 Bash、rsync、lsof、JDK 17+、Node.js（仓库推荐 22.22.1）、npm、Docker 和 MySQL 8.0 镜像或拉取权限。首次准备会下载构建依赖和 Chromium。全量复测还需要本地驱动目录，默认 `../data/alone/drivers`，也可以把 `CLOUDDM_DRIVERS` 设为其绝对路径。目录下需有 `MySQL Connector J/8.4.0/files.idx` 及索引中的 JAR。选中有实库配置的产品时，脚本还会复制目录下的驱动索引及 JAR。

```bash
(
  set -eu
  S=skills/verify-clouddm
  BUILD=$("$S/scripts/prepare")
  trap 'rm -rf -- "$BUILD"' EXIT
  BUILD="$BUILD" "$S/scripts/catalog"
  "$S/scripts/verify" "$BUILD" all
)
```

`prepare` 复制当前工作树的 backend、frontend、tests/ds-test 到 `test-work/verify.*`，包含未提交源码。运行 Gradle Wrapper 的 `:boot-alone:installDist customFatJar`，构建 Web、Alone 和当前启用的开源插件，再安装 Playwright。源码变化后重新准备。只改验证场景时，同一个构建目录可以在退出子 shell 前多次使用。

每次 `verify` 都启动新容器，确认 MySQL TCP 登录成功且 `cdmgr` 无表。它分配独立的 HTTP 和 RSocket 端口，使用随机密码、独立运行目录与浏览器上下文。不要连接共享 CloudDM 或复用 8222 登录状态。端口冲突时重跑，保留占用者。

脚本运行 `DmAloneLauncher`，在向导测试连接、设置管理员密码和实例 ID 并提交。迁移完成、写出 `.restarting` 且初始化 JVM 正常退出后由脚本拉起完整服务。生产守护进程的重启能力需另测。以登录后出现 `doctor` 且 `ready: true` 为就绪标志。

## Doctor

`scripts/verify` 中的 `doctor()` 在管理员通过登录页进入个人资料后自动做只读检查。确认本轮 Java PID 持有监听端口、`GET /health/ready` 返回 200 和 `ready`、`dm_sys_console` 的 READY 节点与向导 ID 相同、页面账号和版本正确、页面引用的入口 JS 和本轮构建逐字节相同。

异常时先查 `steps.jsonl` 的 `launch`、`migrated`、`doctor` 和最后成功的动作。若缺少 `doctor`，用 `install` 单独重跑基线。主题在登录前检查，须等登录后核验完成再采信整轮结果。

## Drive

在 Launch 子 shell 中把最后一条命令换为所需范围。可用分组、单个 ID 或逗号分隔的组合，重复 ID 只跑一次。

```bash
"$S/scripts/verify" "$BUILD" install
"$S/scripts/verify" "$BUILD" core,common
"$S/scripts/verify" "$BUILD" query
"$S/scripts/verify" "$BUILD" datasources
"$S/scripts/verify" "$BUILD" workflow
"$S/scripts/verify" "$BUILD" management
"$S/scripts/verify" "$BUILD" ds-mysql,instance-test,sql-execute
"$S/scripts/verify" "$BUILD" ticket-create,permissions
```

- `core` 通过 `.jdbc-test-button`、`.wizard-next-button` 和登录表单完成新装，切换外观、保存和取消资料编辑、用鼠标与键盘访问安全页。
- `common` 通过新浏览器中的子账号完成首次改密和退出，检查登录反馈、语言、布局、旧书签、离线资源与共用控件。
- `query` 逐个检查 SDK 数据源的部署选项、产品卡片、草稿和实库连接。用 `datasources` 单独跑全部 `ds-*`。`sql-start` 优先在空工作台执行。其余实例与 SQL 场景按条目操作真实的 MySQL、编辑器、结果表格和对象树。
- `workflow` 检查工单及备份、环境与发布流、Git、SSO、审批和消息集成的可用入口与表单。[数据导入工单](features/workflow/ticket-import.md) 的 `ticket-import` 会在本轮临时 MySQL 中通过界面分别提交 CSV、JSON、SQL、XLSX，审批并确认执行，逐单回读目标表。核对创建页字段映射、详情只读 SQL 和下载文件的完整字节。逐句比对转换后的 SQL 附件与执行任务。显式开启事务，验证原生 SQL 多表冲突回滚和 CSV 按行分批后的文件内主键冲突回滚。另从四种格式的导出工单下载原件，回导临时表，核验摘要及逐列结果。工单详情和相似工单会在本地提交一张只含 `SELECT 1;` 的工单。发布流详情会创建内置发布流，确认通知与回调关闭后触发同样的只读变更，核对自动刷新后的关联工单。两条路径均不审批或确认执行。配置草稿不能证明外部服务可用。若设置 `CLOUDDM_ROLLBACK_PLUGIN_JAR` 指向匹配宿主的 `cdm-data-rollback-*.jar`，`rollback-backups` 会在隔离容器内加载回滚插件并开启 MySQL Binlog，完整实测偏好开启、三行基线回滚、原 SQL 注释头预览、手动删除与采集失败重试闭环。
- `management` 检查账号、角色、授权、偏好、日志、控制台与 Worker、插件、安全规则和 AI 设置。

需要测试实例时，`mysql-setup` 在同一临时容器创建 `codex_lab.probe`，写入 `(1, cloudcheck)` 并创建仅有该库权限的账号。随后从新增实例页测试连接、注册 `codex_mysql`，在列表和元数据库核对。该准备步骤单独记账。需要实例的场景在注册项声明 `mysql: true`。驱动缺失或实例准备失败时，只将依赖该实例的场景记为阻塞，其他场景继续运行。常规场景从 UI 操作。单独启用 `operations` 时也会调用工作台和工单的产品接口。不要手写元数据库或给前端内部状态赋值。需要不同权限、专用插件或外部依赖的场景见各条目的 Preconditions 和 Gotchas。

## Live connections

`datasources` 对每个 SDK 类型独立执行“实例 → 新增 → 测试连接”。`all` 和 `query` 也包含这些检查。MySQL 自动使用临时库，其余类型按[配置模板](connections.example.json)的键名提供已授权的真实测试端点。按实际产品和兼容模式分别配置。仅有兼容协议的其他产品不能代替目标库。

从仓库根目录运行以下命令创建私有副本，只在本机填写。文件可只包含本次选中的键，`null` 表示未配置。测试结束后删除临时副本。

```bash
mkdir -p test-work
export CLOUDDM_CONNECTIONS="$(mktemp "$PWD/test-work/connections.XXXXXXXX")"
cp skills/verify-clouddm/connections.example.json "$CLOUDDM_CONNECTIONS"
```

例如，以下地址和密码仅作格式示例。

```json
{
  "PostgreSQL": {"host":"127.0.0.1","port":5432,"database":"app_test","user":"reader","password":"example"},
  "Redis": {"host":"127.0.0.1","port":6379,"password":"example"},
  "Kafka": {"host":"127.0.0.1","port":9092}
}
```

- `host` 不含协议和端口。Etcd、ElasticSearch、OpenSearch 默认使用 HTTP，可设 `scheme` 为 `https`。`user` 和 `password` 对应账号和密码，缺省时按已有字段选择认证方式。`auth` 可显式指定页面选项。
- `database` 对应 Catalog、Oracle Service Name、Hana 租户数据库或 MaxCompute 项目。Schema 单独写 `schema`。OceanBase 可用 `用户@租户`。Hologres 和 MaxCompute 的 `user`、`password` 对应 Access Key、Secret Key。MaxCompute 省略地址，在 `select` 中按“接入点”选择地域。
- `driver` 可指定驱动家族的显示名。`select` 和 `fields` 分别按中文界面的字段标签指定下拉选项和文本值。不要把凭据放在字段名或驱动名中。优先使用最小权限的测试账号。
- 缺驱动时，可在 Launch 子 shell 中用下列命令替换最后一条。设置 `CLOUDDM_FETCH_DRIVERS=1` 会点击页面的下载按钮，驱动随本轮临时运行目录清理。可用 `ds-postgresql,ds-redis,ds-kafka` 等组合单独复测。

```bash
CLOUDDM_FETCH_DRIVERS=1 "$S/scripts/verify" "$BUILD" datasources
```

每项在取消切换后填写真实连接信息。除临时 MySQL 准备步骤外，不保存实例，不执行外部业务写入。核对 `connect-request`、`connect-result`、`ds-*-connected` 成功提示。要求 `POST /api/entry/datasource/connectDs` 的 HTTP 状态成功、`success` 与 `data.success` 均为 `true`，且页面显示“测试连接成功”。返回版本时只记录数字版本片段。填写后只截取成功提示，不保留参数或原始报错。未配置、缺插件或驱动记为 `BLOCKED`，连接返回失败、请求超时或页面断言不符记为 `FAIL`。单独执行的原生查询不能替代上述检查。连接通过不代表查询、编辑或工单等扩展规程通过。

## Operations

在 Launch 子 shell 内单独运行写入复测。`all`、`query`、`datasources` 和普通 `ds-*` 入口均不会触发本节的外部写入。`operations` 省略列表时逐一测试全部 SDK 类型，也可只选部分类型。

```bash
"$S/scripts/verify" "$BUILD" operations ds-mysql,ds-postgresql,ds-redis
"$S/scripts/verify" "$BUILD" operations
```

MySQL 使用本轮容器的 `codex_lab`。其他类型按 [Live connections](#live-connections) 提供私有配置，逐项加上 `"allowWrites": true` 和 `namespace`。仅使用可丢弃的、已授权的独立测试环境。账号需有创建相应对象、读写和清理权限。脚本只创建测试对象，目标库和 Schema 需已存在。CloudDM 元数据库和工单记录随临时环境销毁，外部数据库审计日志可能保留。

```json
{
  "PostgreSQL": {"host":"127.0.0.1","port":5432,"database":"app_test","user":"tester","password":"example","allowWrites":true,"namespace":["app_test","public"]},
  "Redis": {"host":"127.0.0.1","port":6379,"allowWrites":true,"namespace":["0"]}
}
```

`namespace` 按工作台实例下的路径逐级填写字符串，连接表单的 `database`、`schema` 仍按产品要求单独填写。工单选项必须匹配同一实例和路径，缺失时阻塞。其他类型也按实际插件返回的层级选择。

| 工作台路径 | 配置示例 | 适用场景 |
| --- | --- | --- |
| 库 | `["app_test"]` | MariaDB、TiDB、OceanBase MySQL 模式、MongoDB、ClickHouse、PolarDbX、GreptimeDB |
| Schema | `["CDM_TEST"]` | Oracle、达梦、KingbaseES Oracle 模式、GoldenDB Oracle 模式 |
| 库和 Schema | `["app_test","public"]` | PostgreSQL、Greenplum、Cloudberry、CockroachDB、PolarDBPg、openGauss。SQL Server、KingbaseES SQL Server 模式和 Hana 按实际名称填写 |
| Catalog 和库 | `["default_catalog","app_test"]` | StarRocks、Doris 等，名称以实际 Catalog 为准 |
| 逻辑库 | `["0"]` | Redis、Valkey |
| 模型和库 | `["TREE","root.cdmops"]` | IoTDB 专用 TREE 库，事先准备，脚本只创建和删除测点 |
| 无下级库 | `[]` | Kafka、Etcd、ElasticSearch、OpenSearch |

1. 使用真实连接测试并注册本轮实例。通过登录浏览器的工作台接口和 WebSocket 执行命令，每次重新建立会话。仅操作随机命名的 `cdm_probe_*` 表、集合、索引、测点、主题或键。键值库先检查键不存在。
2. 插入后读到 `101`，修改后读到 `202`，删除后验证记录消失。IoTDB 和 GreptimeDB 以相同时间和主键覆盖。Kafka 验证追加和消费，单条消息的原地修改与删除不适用，清理主题不计作删记录。
3. 使用同一隔离环境的管理员通过工单接口提交一次写入，按内置流程审批、确认立即执行。禁止强制提交和跳过规则。核对工单 `FINISHED`、执行任务和全部语句 `FINISH`，打开详情页检查标题与编号并留证，再独立回读 `303`。此流程不验证多人权限、外部审批、回滚或每个 UI 按钮。
4. 测试对象创建后在 `finally` 中清理。若进程中断、创建响应超时或出现 `cleanup-failed`，根据 `operation` 记录及目标库核实残留，仅清理确认属于该轮的对象。禁止批量删除同前缀对象。

## Evidence

第一行给出 `test-work/evidence/<本轮 ID>` 的绝对路径。`steps.jsonl` 记录动作、路由、响应状态、迁移、身份和关键回读。`results.json` 逐项记录状态和原因。对照动作前后的 PNG 和 ARIA 文本，核实真实副作用，如用户名行、实例记录、文件或执行结果。禁止保存密码、会话、请求体和原始配置。只在已有生产边界模拟外部依赖。若使用试运行，实际检查文件、网络请求和 Git 引用以确定跳过了哪些动作。

只有 `cleanup`、最终 `PASS` 和退出码 0 同时成立才能报告整轮通过。退出码 1 表示断言或运行失败，退出码 2 表示存在 `BLOCKED` 且无失败。初始化中断时尚未生成的条目均属未执行。单报 `skippedSqlErrors`，迁移历史成功不能证明每条 SQL 成功。不要从一条通过的路径推断其他入口、扩展规程或外部服务已经通过。

用 [operations-report](scripts/operations-report) 合并一次或多次已完成的写入复测。传入每轮首行给出的证据目录，使用最新开始的一轮覆盖同一类型的旧结果。报告校验逐步回读、审批、执行、页面留证和清理记录。未选择的类型显示未运行。Kafka 所有可执行步骤成功时，运行器记录 PASS，汇总按 PARTIAL 计入。

```bash
"$S/scripts/operations-report" "$RUN1" "$RUN2" > "$RUN2/operations-summary.md"
```

## Cleanup

`verify` 关闭浏览器，仅终止本轮 Java 子进程、按容器 ID 删除本轮 MySQL 及匿名卷，删除运行目录。正常完成全部所选场景后，脚本核对结果 ID 和所选 ID 完全一致，并检查每组截图和 ARIA 文件在清理后仍非空。Launch 的退出陷阱只删除本轮构建副本。保留证据并检查截图、快照和步骤文件在清理后仍可读，不提交临时产物。

若宿主被强制终止，先按 `steps.jsonl` 中的容器名、PID、端口以及进程的 `-Dapp.home` 核对归属。只清理匹配资源，禁止按进程名批量终止或清空整个 `test-work`。

## Helpers

- [prepare](scripts/prepare) 的标准输出只有构建路径，构建日志写到标准错误。用法见 Launch。
- [verify](scripts/verify) 载入 [场景模块](scenarios/)，省略选择器时等同 `all`。用法见 Drive。
- [catalog](scripts/catalog) 从当前工作树解析路由、侧栏与 SDK 类型，检查场景、条目、命令及相对链接。新增或变更前端功能时同步更新场景与 `features/` 条目，再按下列命令刷新索引并校验（日常维护可配合 `$maintain-verification-skill`）。已安装前端依赖时可省略 `BUILD="$BUILD"`。

```bash
BUILD="$BUILD" "$S/scripts/catalog" --write
BUILD="$BUILD" "$S/scripts/catalog"
```

- [loading-proxy](scripts/loading-proxy) 仅监听回环地址的本地延迟/故障代理，用于 [sql-workspace](features/query/sql-workspace.md) 慢响应与 `browse/listLevels` HTTP 503 复测，不记录凭据或请求体。用法：`skills/verify-clouddm/scripts/loading-proxy <mode.json> [port=6089] [target=http://127.0.0.1:8222]`。
