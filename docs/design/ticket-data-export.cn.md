# 工单查询结果导出设计

**当前已完成第 14 步。** SQL 工单已支持选择导出用途和格式。提交时逐句校验只读性，内置和外部审批均展示用途及格式。Worker 能按语句生成并发布文件，Console 已登记文件并提供进度汇总、导出文件列表查询、下载授权以及受保护的 HTTP 流式下载（含断开取消、提交前后错误处理与下载审计）；工单详情页已接入整单与逐条实时进度、导出文件状态、浏览器原生下载链接及中英文国际化。三种部署模式端到端联调与真实浏览器/异常场景验收待第 15 步完成。当前可用范围见[实施进度](#实施进度)。

导出工单只读，不能开启数据回滚备份。确认执行时页面隐藏备份开关，服务端在确认与创建任务时均拒绝同时指定导出和回滚备份。

下文用“已实现”描述当前仓库行为，用“待实现”描述已确定的产品目标，用“建议”标记尚未定案的实现选择。

| 阅读主题 | 章节 |
| --- | --- |
| 产品与权限 | [产品范围](#1-产品范围) · [账号、审批与下载权限](#4-账号审批与下载权限) · [用户操作与下载接口](#11-用户操作与下载接口) |
| 执行与存储 | [架构与职责](#2-架构与职责) · [从申请到发布](#3-从申请到发布) · [数据模型与状态](#5-数据模型与状态) · [结果文件与格式转换](#6-结果文件与格式转换) |
| 传输与运维 | [Control 与 Bulk 通道](#7-control-与-bulk-通道) · [部署与下载路由](#8-部署与下载路由) · [配置、存储与清理](#9-配置存储与清理) · [重试与异常恢复](#10-重试与异常恢复) |
| 开发协作 | [实施进度](#实施进度) · [验证边界](#验证边界) · [同步更新约定](#同步更新约定) |

## 1. 产品范围

申请人通过现有 SQL 工单提交一条或多条只读 `SELECT`，整单选择一种格式。审批通过并确认执行后，Worker 异步查询，在本地为每条语句生成一个文件。目标体验是申请人在工单详情中按语句查看结果，点击链接后由浏览器原生下载。浏览器只访问 Console，无需访问 Worker 网络或文件系统。

| 决策 | 当前约定 |
| --- | --- |
| 工单类型 | 复用 `DM_QUERY`。`SqlTicketPurpose.EXECUTE` 表示普通执行，`EXPORT` 表示数据导出 |
| 语句范围 | 只允许只读查询。每个任务恰好一条语句，每条语句恰好一个结果集。允许零行结果 |
| 导出格式 | `CSV`、`SQL`、`JSON`、`XLSX`。四种格式共用结果文件读取和转换 SPI |
| 执行和脱敏 | 经审批的导出按主账号执行，按主账号判定脱敏。SQL 审计保留真实确认执行人 |
| 下载授权 | 默认仅申请人可下载。审批人和执行人仅因参与流程不会获得下载权 |
| 发布单位 | 每条语句独立发布。不同语句不共享数据库快照，也不承诺整单原子发布 |
| 首期存储 | 执行 Worker 的本地文件系统。远程文件系统、AWS S3、阿里云 OSS 为扩展方向 |

例如，一张 CSV 工单包含两条查询。第一条返回 200 行，第二条返回零行。任务完成后有两个文件，分别为 `result-1.csv` 和 `result-2.csv`，第二个文件只有表头。若第二条转换失败，第一条已发布的文件仍保留。重试未完成任务时，第一条无需重新查询。

## 2. 架构与职责

```mermaid
flowchart LR
    U[浏览器] -->|提交与审批| C[入口 Console]
    U -->|下载文件| C
    C -->|工单、任务、审计及文件元数据| M[(平台数据库)]
    C -->|Control 调度与状态| W[执行 Worker]
    W -->|只读查询| D[(业务数据源)]
    W -->|写入类型化结果| T[内部结果文件]
    T --> P[格式转换插件]
    P -->|写入和发布| S[ExportStorage]
    C -->|本机持有 Bulk 连接| R[BulkFileReader]
    C -->|集群内部 HTTP Forward| O[持有连接的 Console]
    O -->|Bulk Request-Stream| R
    R -->|按文件键读取| S
```

图中实线均表示已实现的能力（端到端部署联调见第 15 步）。下载路径上的箭头表示请求方向，文件字节沿原路返回。Alone 的 JVM 内调用见第 8 节。

| 组件 | 职责 | 代码入口 |
| --- | --- | --- |
| Console 工单服务 | 校验只读语句，保存用途和格式，创建执行作业，拆句、分析、打包、准备审计，汇总进度、文件列表、下载授权与受保护 HTTP 流式下载 | [ApprovalController][approval-controller]、[ApprovalControlServiceImpl][approval]、[AutoExecServiceImpl][job-service]、[TicketExportDownloadService][download-service] |
| Worker 作业服务 | 校验任务包，管理会话、执行顺序和重试 | [AutoExecJob][job]、[AutoExecExport][export] |
| Worker 结果接收 | 按类型写入中间文件，统计行数，控制读写和释放 | [SessionAgent][session]、[FileOnlyResultSetRowsBuild][rows] |
| 格式插件 | 从中间文件逐行读取，向调用方提供的输出流写入 | [plus-file-convert][converters] |
| 存储与清理 | 并发、容量、临时文件、发布、读取、过期回收 | [ExportStorage 及本地实现][storage] |
| Console 上报服务 | 校验 Worker，登记文件，更新任务状态，协调过期清理 | [ExecJobRServiceProvider][report] |
| 传输层 | 定位 Worker 的 Bulk 连接，执行本地读取或跨 Console 转发 | [cg-rpc][rpc]、[ConsoleBulkFileRouter][router] |

平台数据库保存任务和文件元数据。Worker 承担结果集读取、格式转换和文件存储。Console 在下载时按需转发字节，设计上无需保存一份完整的用户导出文件。

## 3. 从申请到发布

```mermaid
sequenceDiagram
    participant C as Console
    participant M as 平台数据库
    participant W as Worker
    participant D as 数据源
    participant S as Worker 本地存储
    C->>C: 校验用途与格式，逐句检查行内或附件 SQL
    C->>M: 保存工单用途和格式，审批后创建作业与逐句任务
    C->>C: 分析整单、准备 SQL 审计、生成任务包
    C->>W: Control 下发作业及任务包信息
    W->>C: 确认接单，按需分块拉取任务包
    W->>W: 校验包大小及 MD5，建立作业会话
    loop 每条待执行 SELECT
        W->>C: TASK_START
        W->>S: 申请导出名额，创建暂存文件
        W->>D: 执行查询
        D-->>W: 逐行读取结果
        W->>S: 写入并关闭内部结果文件
        W->>S: 转换到暂存文件，校验行数和字节数
        alt 查询和转换成功
            W->>S: 原子发布，取得文件键和 SHA-256
            W->>C: TASK_FINISH 携带文件元数据
            C->>M: 同一事务登记文件并完成任务
        else 失败
            W->>S: 放弃未发布文件
            W->>C: 按作业策略上报重试、跳过、失败
        end
    end
    alt 所有语句已完成或按策略跳过
        W->>C: JOB_FINISH
    else 作业因失败退出
        W->>C: JOB_FAILED
    end
```

### 3.1 工单与任务包

- `DmAddTicketFO.purpose` 省略时默认 `EXECUTE`，普通执行不能指定 `exportFormat`。选择 `EXPORT` 必须提交 `CSV`、`SQL`、`JSON` 或 `XLSX` 之一。新请求仅传格式会被拒绝。
- 创建事务开始前，Console 用申请人身份分析 `INLINE` 的 `rawSql` 或 `ATTACHMENT` 的 `attachmentId` 对应的 SQL 文件。附件沿用文件类型、归属和有效期校验，按 UTF-8 流式读取。分析跳过改写、血缘和脱敏。空脚本、解析失败或任意一条未通过[只读检查][validator]都会阻止整单创建，`force` 不跳过该检查。大附件提交会增加一次完整扫描。
- `ApprovalMO` 将用途和格式保存在 `ticket_info`，无需改表。历史 SQL 工单缺少用途时，已有格式的按导出处理，未配置格式的按普通执行处理。`DmQueryTicketVO` 对 `DM_QUERY` 返回 `purpose` 和 `exportFormat`。`DM_CHANGE` 不参与该分支。
- 确认人不能替换已审批的用途或格式。导出支持立即执行和定时执行，拒绝手动完成和整单事务。自动确认沿用立即执行。
- `AutoExecCreateMO` 将格式传给作业配置 `RsExecAutoJobConfigObj`，再通过 `AutoExecJobDTO` 下发。普通工单中的 `SELECT` 也可能启用 `fileOnly`，只有设置了导出格式才进入发布分支。
- Console 对待执行 SQL 逐条重新分析，跳过在线查询的 LIMIT 改写。每个任务须恰好解析出一条语句，类型集合必须恰好为 `SELECT`。分析出的资源行为只允许 `READ` 和数据源注册表判定可豁免的普通内置函数 `CALL`。锁、写入、导入导出、未豁免的程序调用等行为会使打包失败。包生成成功后才下发，避免混合语句先执行一部分。
- Worker 再次检查 `Requester.TICKET`、语句类型和 `fileOnly`。数据源会话请求只读和自动提交，驱动对只读标志的支持程度不同。只读准入依赖 Console 的拆句及行为分析，接入新数据源时需检查实际识别能力。
- 任务包按作业缓存为 `temporary/exec/<jobId>.tasks.zip`。Worker 校验大小及 MD5，缓存不匹配时重新拉取。任务包包含执行请求，与用户可下载的结果文件分开管理。

### 3.2 单条语句的完成条件

1. Worker 根据格式查找 `FileFormatConvert`，再调用 `ExportStorage.create()`。创建成功即占用一个导出名额，覆盖查询和转换。
2. `SessionAgent` 异步执行查询。`fileOnly` 将查询请求、列元数据和类型化行写入 `temporary/ticket-results/` 下的内部文件。结果队列传递元数据、计数和阶段消息，行内容不回显给 Console。
3. 消费方校验批次、查询及结果集标识。必须收到成功的批次结束消息、唯一的元数据和最终行数。缺少结果集、出现多个结果集、返回更新计数或结束时报告失败，均不能发布。
4. 转换器通过 `convertToStream` 将结果写入 `ExportWriteSession.outputStream()`。转换器检查行结构、字段可读性及读取范围，Worker 校验返回行数等于最终查询行数。
5. 发布前再次检查线程中断和超时。本地实现关闭输出流，检查实际文件大小与写入计数，取得写入过程中计算的 SHA-256，再在同一目录内原子移动文件。零行结果也执行上述检查。
6. 退出转换作用域时释放内部结果文件。只有发布成功才立即上报 `TASK_FINISH`，其中 `affectLine` 表示导出行数。Console 在同一数据库事务中登记文件和更新任务。文件系统发布和数据库事务之间仍存在故障窗口，详见第 10 节。

### 3.3 通用执行进度

进度分为整单和当前语句两个层级。Console 根据工单任务列表、`execOrder` 和持久化状态展示第几条 SQL 正在执行、多少条已完成。Worker 只提供当前语句本次尝试的快照。跳过和重试可能让执行序号与完成数量不同。

已实现的控制接口 [AutoExecRService.queryProgress][auto-rpc] 按 `jobId` 查询，返回 [AutoExecProgress][progress] 或 `null`。快照由 `AutoExecJob` 持有，执行线程整体替换不可变快照，RPC 读取时无需扫描结果文件或查询数据源。作业不存在、尚未开始执行语句、重试等待中或本次尝试已结束时没有快照。调用方不能凭空快照判断作业成功或失败。

| 字段 | 语义 |
| --- | --- |
| `queryId`、`batchId` | 分别定位语句及本次尝试。切换语句或重试后丢弃上一次计数 |
| `phase` | 当前执行阶段，见下表。阶段切换后按新阶段解释计数 |
| `unit` | 计数单位为行（`ROWS`）、语句（`STATEMENTS`）或字节（`BYTES`）。当前 SQL 和导出执行路径按行计数 |
| `processedCount` | 已观察到的处理量。驱动尚未返回计数时从 0 开始，不能推断数据库未处理数据 |
| `totalCount` | 可空的总量。`null` 表示未知，0 表示已确认总量为零，负数按未知处理 |
| `estimated` | `true` 表示总量为估算值，允许实际数量超过估算值。估算为零或总量未知时统一返回 `totalCount = null`、`estimated = false` |

| 阶段 | 当前计数与总量 | 建议展示 |
| --- | --- | --- |
| `EXECUTING` | 普通 SQL 开始执行。收到驱动返回的更新计数时累加影响行数，总量未知 | 执行中。有可用的计数时展示已影响 N 行 |
| `QUERYING` | SELECT 查询中，按接收方报告更新行数，总量未知。文件接收方写入时约每秒报告一次 | 已查询 N 行 |
| `CONVERTING` | 已转换行数从 0 开始，总量为本次查询实际落盘行数 | 已转换 M / N 行。仅在总量为正且准确时计算百分比 |
| `PUBLISHING` | 保留已校验的转换行数与准确总量，直至文件发布和完成上报结束 | 正在发布文件。零行文件也需要发布 |

例如，查询阶段可能返回 50,000 行且总量未知。查询完成共 80,000 行后，转换阶段从 0 / 80,000 开始。零行查询进入转换阶段时两个计数均为 0，页面不计算百分比。行数达到总量不代表发布完成，下载条件仍由任务和文件状态决定。

进度统计不额外执行 `COUNT(*)`。普通 JDBC 语句可能只在结束时返回影响行数，期间只能展示执行阶段。后续分批 DML 订正或 OnlineDDL 可利用已有的执行计划、`information_schema` 统计或数据库原生进度信息，当前未接入这些估算来源。估算仅作展示，不能用于完整性校验或完成判定。例如预计 100,000 行，实际已处理 120,000 行时，展示已处理 120,000 行，不截断计数，也不显示 120% 的完成率。

本次将内部导出专用 RPC 收敛为通用接口，调用端和 Worker 需使用一致的方法名及返回结构。Console 已通过 `POST /api/entry/approval/queryAutoExecProgress` 汇总整单任务计数与当前语句执行快照（仅在 `EXECUTING`/`PAUSING` 且心跳有效时读取 Worker 快照，Worker 不可达或快照已过期时回退到持久化执行中任务，不因进度查询失败阻断页面）；前端[工单详情页][ticket-detail]与[进度格式化模块][ticket-progress]已接入整单计数与逐条实时阶段/处理量展示。

## 4. 账号、审批与下载权限

**审批授权本次导出按主账号执行。真实操作人保留在审计中。** 这项约定会影响敏感字段最终是否以明文出现在文件里，审批人可以在工单详情查看用途、SQL 和格式。

| 场景 | 身份及处理 |
| --- | --- |
| 提交及审批 | 复用现有工单申请、审核、确认执行和执行人权限检查 |
| 导出打包分析及脱敏 | `AnalysisQueryOptions.currentUid` 使用 `AuthDal.ROOT_USER_UID`。现有主账号逻辑关闭值处理，不自动套用申请人的脱敏规则 |
| SQL 审计 | `prepareAudit` 使用 `job.uid`。人工确认保留确认执行人，自动确认沿用现有工单主账号身份。任务包归属也保留 `job.uid` |
| 在线查询导出 | 沿用当前用户的权限及脱敏规则，转换器保留 `usingValueProcess` 控制的脱敏 SPI |
| 文件列表与下载授权 | 工单查看者可见用户侧文件元数据，下载权限按同主账号及工单申请人独立校验。审批权、执行权、查看工单权和主账号查看他人申请均不自动授予下载权；HTTP 下载接口复用现有会话 Cookie 鉴权并记录下载审计 |

这里的主账号指平台身份，数据库连接继续使用工单绑定的数据源配置。以后若要按申请人或指定用户约束导出，可引入独立的 `operateUid` 参与权限和脱敏决策，保留实际操作人的审计字段。当前没有启用该扩展。

例如，甲申请导出，乙审批，丙确认执行。导出时按主账号判定脱敏，SQL 审计记录丙。按首期下载策略，甲有权下载，乙和丙不会因审批或执行自动取得下载权。即使甲在查询控制台只能看到脱敏值，审批通过的文件也可能包含原值。

## 5. 数据模型与状态

### 5.1 标识与关联

| 标识 | 产生和使用方式 |
| --- | --- |
| 工单业务 ID | 通过作业的 `dependOnBizId` 关联原工单 |
| `jobId` | 一次自动执行作业。按 `execOrder` 排列多条 `dm_exec_auto_task` |
| `queryId` | 创建单条任务时分配，供任务状态和 SQL 审计关联。重新执行可复用 |
| `runId` | 每次重新运行整单生成一次 UUID，区分同一任务的不同轮执行 |
| `retryCount` | 单条语句在本轮从 0 开始的重试次数，上报的本轮执行次数为 `retryCount + 1` |
| `batchId` | `autoexec-<runId>-<queryId>-<retryCount>`，标识一次实际尝试。完整值随结果文件记录落库 |
| `fileId` | `dm_exec_auto_task_file.id`，后续面向用户的下载定位标识 |
| `fileKey` | 存储层内部键，和展示文件名分离。浏览器不能指定该值 |

[Flyway 迁移][migration] 同时创建文件表和 Worker 的 Bulk 连接归属字段。已存在的迁移保持不变，后续结构变更使用新迁移。

### 5.2 文件表

[文件实体][file-do]与[Mapper][file-mapper]维护 `dm_exec_auto_task_file`。作业通过任务关联文件，无需在文件表重复保存 `jobId`。

| 字段 | 含义 |
| --- | --- |
| `auto_exec_task_id`、`batch_id` | 联合唯一键，同一尝试重复上报只登记一次。`batch_id` 长度为 255 |
| `worker_seq_number`、`storage_type`、`file_key` | 物理文件定位。首期为执行 Worker 和 `LOCAL` 存储 |
| `file_name`、`file_format` | 展示名 `result-<execOrder>.<扩展名>` 和格式枚举名 |
| `file_size`、`row_count`、`file_sha256` | 字节数、数据行数及发布时写入的 SHA-256。表允许摘要为空，本地发布返回摘要 |
| `status`、`expire_time_ms` | 文件状态及毫秒级绝对到期时间。按这两列建立过期索引 |

### 5.3 三类状态分别维护

- **作业**管理调度、打包、执行、失败、终止和完成。导出作业关闭整单数据库事务，文件一旦发布无法靠数据库回滚撤销。
- **任务**记录每条语句的执行结果。成功从 `EXECUTING` 到 `FINISH`，失败按策略重试、跳过或置为 `FAILED`。跳过沿用 `CANCELED`。导出成功不经过事务任务的 `WAIT_CONFIRM`。
- **文件**只有发布成功后才插入记录，依次为 `READY`、`EXPIRED`、`DELETED`。生成中和失败由任务状态表达。临时文件没有下载记录。已完成的任务可以关联已过期或已删除的文件。

Console 接收带文件的完成消息时检查 Worker 身份、作业归属、作业状态、任务状态和导出配置。已完成任务的重复消息直接忽略，数据库唯一键进一步防止重复插入。连接代次只用于路由，不参与文件唯一键。

## 6. 结果文件与格式转换

### 6.1 三种文件的用途

以下路径均相对于 Worker 的 `GlobalConfUtils.getAppDataHome()`。一个 Worker 应独占自己的数据目录，部署时应保留其稳定的节点标识和持久化卷。

| 文件 | 内容 | 使用期限 |
| --- | --- | --- |
| `temporary/exec/<jobId>.tasks.zip` | Console 生成的执行请求包 | 成功完成后删除，其他情况下可经校验后复用 |
| `temporary/ticket-results/<随机标识>.dat` | 查询请求、列元数据和类型化结果行 | 仅供本次转换读取。失败、转换结束或会话关闭时释放。Worker 启动时清理遗留文件 |
| `ticket-export/` | 写入中的 `.writing-*.part` 和已发布的最终文件 | 暂存文件在失败时放弃，最终文件按到期时间清理 |

在线查询可以回显结果，也可以缓存结果。`ResultStorage` 中的 `outputStream` 负责写内部格式，`fileService` 负责内部文件的创建和删除，`cacheFile` 是实际文件。工单导出复用这套内部格式，最终交付的文件由 `ExportStorage` 管理。中间结果文件读写流（[FileResultSetOutputStream][result-out] / [FileResultSetInputStream][result-in]）采用 64 KiB 内存读写窗口，在内存中完成行头/流式字段长度回填与冗余 `setLength` 消除，并复用 UTF-8 编码与流拷贝缓冲区，避免大结果集导出时的百万级小块随机写与 `ftruncate` 系统调用。工单文件通过 Bulk 读取器的 `ticket-export/` 命名空间定位导出对象，工单下载不能暴露内部结果、任务包或任意本地路径。

### 6.2 格式约定

导出按 [ExportFormat][format] 的 MIME 类型查找 `FileFormatConvert`。当前工单传入默认转换选项，读取全部列及全部已接收的行。实际可用性还取决于数据源支持和 Worker 安装的插件。

| 格式 | 输出约定 | 重要限制 |
| --- | --- | --- |
| CSV | UTF-8、首行列名、逗号分隔、CRLF 换行。引号双写，包含分隔符、引号或换行的字段加引号 | NULL 写作无引号空字段，空字符串写作 `""` |
| SQL | 工单能识别单一来源表时使用真实表名生成 `INSERT`，否则沿用导出选项，默认表名为 `table_name` | 执行前核对目标表名、列名与方言 |
| JSON | 顶层数组，每行一个对象，保留布尔、数值、NULL 及合法 JSON 文档的类型 | 转换器对重名键追加避让后缀。上游分析或结果接收仍可能拒绝重名列 |
| Excel | `.xlsx`，使用 `org.dhatim:fastexcel`，以文本单元格写入，分批刷新，超出单表行数时在同一文件中分表 | 超过列数限制时报错。单元格最多 32,767 个字符，过长内容按格式规则截断，截断或脱敏提示采用有限数量的批注。回导由同版本的 `org.dhatim:fastexcel-reader` 逐行读取，区分空字符串与 NULL，字面量转义序列和控制字符只解码一次 |

**位串与数组。** MySQL、MariaDB、TiDB、PolarDB MySQL、PolarDB-X 和 OceanBase MySQL 工单导出按无符号值读取 `BIT`，包括最高位为 1 的 `BIT(64)`。SQL 导出统一选择 `MySqlValueHandler` 处理这些数据源。脱敏后的值按脱敏结果类型输出，未脱敏的 SQL 位串使用 `b'101'` 形式，避免数据库把字符当作字节写入。PostgreSQL 及复用其数组读取器的数据源在工单导出时通过 JDBC 字符流读取原生数组文本，保留下标、多维结构和 NULL。普通查询仍按元素展示数组。CSV、JSON 和 Excel 中旧版按元素保存的数组可通过导入工单回读，遇到截断标记会拒绝导入。含旧数组展示格式的 SQL 需重新导出。

**SQL 回导。** 原生 SQL 导入工单记录 `importFormat=SQL`。SQL 文件使用普通变更附件，按原 SQL 分句、审核和执行。数据库处理表达式和类型转换，事务开关沿用变更工单。不要求选择目标表。单个 SQL 附件可操作多张表。上传原生 SQL 时，创建页自动预览原文，详情展示原文件，下载保留原始字节。

**结构化文件回导。** CSV、Excel 和 JSON 在创建页选择一张目标表并编辑字段映射。映射表只显示源列和目标列，清空目标列名即可忽略该列。提交时按目标数据库方言把映射后的值写入 SQL 文件。工单只绑定这份 SQL 附件，保留数据导入用途和来源格式。提交成功后清理源文件草稿。详情支持查看和下载完整 SQL。行为、规则、数据分析、按配置启用的 AI 分析、外部审批摘要和执行均使用普通 SQL 工单流程。审批摘要可能包含实际数据值。执行时按附件分句，事务、重试、跳过和回滚沿用普通工单的配置和权限。

**转换边界。** SQL 方言负责标识符、表名和 `INSERT` 语法。导入和导出统一通过 `ValueHandler.forType` 按数据源选择值处理器。导入转换原生类型后生成 SQL 字面量，导出按结果类型生成字面量，脱敏后忽略原列类型。字段映射只使用表结构浏览接口返回的可见列。至少选择一个目标列，同一目标列只映射一次。转换保留数值精度、空值和重复行，嵌套 JSON 和没有专用转换器的类型按文本转义。由数据库判断主键、生成列、必填、长度、精度和范围约束。Excel 忽略批注和空行，识别日期和时间，百分比使用单元格实际数值。

**资源配置。** SQL、CSV、JSON 和 XLSX 共用工单附件上传上限，默认 64 MB，可在工单偏好中设置为 1～64 MB。Console 和 Alone 的单文件和整个请求上限均为 64 MB。请求大小包含表单字段和分隔符。附件以 BLOB 保存，写入时还需容纳 SQL 和转义开销。单条 DML 的分析上限独立配置。导入不限制总行数。CSV 和 JSON 不设源列数上限，XLSX 校验单元格地址是否符合格式规范。可映射列以目标表的可见列为准。单条记录的字符数上限沿用上传大小对应的字节数。工作簿仍有解压、共享字符串和单元格安全限制。`clouddm.import.statement-rows` 指定每条 INSERT 的数据行数，取正整数，默认 512。HANA、Oracle、SQL Server 及复用这些方言的兼容库每行生成一条独立的 INSERT。其他数据源按配置行数分批，最后一批写入剩余行。原生 SQL 文件保留原文。

**完整性校验的范围。** 行数相等说明转换覆盖了接收的行。文件大小检查和 SHA-256 用于核对发布字节。允许截断的 LOB 与 Excel 单元格可能只保留前缀。回导需用原件确认文件摘要，再在兼容空表中逐行、逐列对比。导出文件可能超过导入附件限制，脱敏结果也不能恢复原值。普通字段不可读、缺失、超出不允许截断的限制或结果集结构不完整时，任务失败并丢弃暂存文件。

## 7. Control 与 Bulk 通道

分离部署中 Worker 是连接发起方，Console 是 RSocket 服务端。建立连接后 Console 可在相同连接上向 Worker 发起读取请求。两类连接复用现有 TLS、认证和监听端口，分别维护生命周期。

| 维度 | Control | Bulk |
| --- | --- | --- |
| 主要负载 | 调度、状态、进度、小结果及现有任务包分块拉取 | 大文件内容 |
| 服务调用 | 现有 `@RSocketApiClass` RPC 接口 | 独立 Setup、心跳及 Request-Stream Route |
| 可用性 | 沿用 Worker 在线状态及控制连接归属 | 独立注册表和连接代次，断开后单独重连 |
| 故障影响 | 可能影响任务下发和上报 | 文件读取可能失败，不能据此把 Worker 标为离线 |

### 7.1 连接生命周期

1. `BulkRSocketClient` 取得 Worker 身份，通过 `bulk-setup` 注册。`BulkRSocketSessionRegistry` 按 Worker 序列号（WSN）保存请求端，替换旧连接。
2. 传输层 keepalive 间隔 5 秒、存活窗口 30 秒。Worker 连接后发出 `bulk-heartbeat`，成功后间隔 15 秒再次探测。连接建立和单次业务心跳分别限时 10 秒。
3. 心跳被拒绝、超时或连接关闭会释放当前请求端并触发退避重连，退避从 1 秒开始，上限 30 秒。主动停止客户端时取消订阅并释放资源。
4. Console 通过关闭事件清理对应会话。连接失效到被检测之间有时间差，读取时仍需处理连接不存在、代次改变、首块超时或传输中断。控制连接在线不保证文件可读。

### 7.2 文件读取协议

`bulk-file-read` 接收 `BulkFileReadRequest(fileKey, offset, length)`，返回 `Flux<byte[]>`。偏移和长度以字节为单位。`length = null` 表示从偏移读到打开文件时的末尾，显式长度为 0 表示空范围。负值、越界、提前 EOF 和无进展读取均报错。

- 单块最多 **64 KiB**，末块按剩余字节数返回。Console 的 RSocket 接收窗口为 4 块，首块等待上限 15 秒，后续空闲上限 60 秒。
- Worker 在独立有界调度器上执行阻塞文件读取，当前为 4 个线程，每线程最多排队 32 个任务。通用传输许可和导出下载并发限制同时生效。
- 上游按下游需求读取。完成、异常、主动取消均释放通道和许可。读取范围已预留，当前尚未向浏览器承诺 HTTP Range 或断点续传。

## 8. 部署与下载路由

[ConsoleBulkFileRouter][router] 统一接收 WSN 和内部读取请求。文件记录决定向哪个 Worker 取文件，实时的 Bulk 归属决定经哪个 Console 访问该 Worker。

| 部署形态 | 读取路径 |
| --- | --- |
| Alone | 校验 WSN 属于内嵌 Worker，在同一 JVM 调用 `BulkFileReader.read`，沿用存储的过期、读取并发和占用检查 |
| 分离部署，单 Console | 直接在本机 Bulk 注册表查找连接并发起 Request-Stream。无共享归属时使用代次 0 |
| 多 Console，入口持有 Bulk 连接 | 读取 `dm_sys_worker`，按当前代次匹配本机注册表后发起读取 |
| 多 Console，其他节点持有连接 | 入口 Console 校验目标节点租约及 `READY` 状态，发起一次签名 HTTP Forward，归属节点复核代次后读取 |

### 8.1 归属和代次

| 事件 | `bulk_owner_instance_id` | `bulk_connection_generation` |
| --- | --- | --- |
| 集群中首次建立或重新建立 Bulk 连接 | 写入接入连接的 Console 实例 ID | 在同一事务内递增并回读，即使仍连接到原 Console 也递增 |
| 当前连接释放 | 仅在实例 ID 和代次都匹配时清空 | 保留最后一次代次 |
| 旧连接迟到的关闭回调 | 条件不匹配，不能清除新归属 | 不变 |
| Control 心跳、工单执行或文件下载 | 不因这些操作而变更 | 不变 |

例如，连接从 Console A 的第 7 代迁移到 B 的第 8 代。A 收到旧连接关闭事件时，不能清掉 B 的记录。绑定第 7 代的转发请求必须失败，新的下载请求重新解析归属。正在传输的响应不自动拼接到另一条连接。

### 8.2 跨 Console 流式 Forward

```mermaid
sequenceDiagram
    participant U as 浏览器
    participant A as 入口 Console A
    participant B as Bulk 归属 Console B
    participant W as Worker
    U->>A: GET /api/entry/approval/downloadAutoExecExportFile
    A->>A: 校验申请人、工单归属、文件状态和有效期
    A->>B: 已签名的 HTTP POST，携带 WSN、代次、读取范围
    B->>B: 校验集群签名、租约、归属和代次
    B->>W: bulk-file-read
    loop 按下游需求传输
        W-->>B: 返回最多 64 KiB
        B-->>A: 长度前缀及文件字节
        A-->>U: 只写文件字节
    end
    B-->>A: 长度为 0 的结束帧
    A-->>U: 完成响应
```

内部接口为 `POST /internal/cluster/forwardBulkFile`，复用集群签名机制，校验来源、目标、路径、时间戳、nonce、截止时间和请求体。当前 15 秒截止时间约束请求准入，已开始的大文件可以继续传输。接收端只处理本机当前代次，禁止再次转发。

内部响应类型为 `application/vnd.clouddm.bulk-stream`。每帧由 4 字节大端长度和对应数据组成，长度 0 表示正常结束。非法长度、缺少结束帧或读到半帧都视为失败。入口取消订阅时关闭内部 HTTP 请求。帧头和结束帧只在 Console 之间使用。

## 9. 配置、存储与清理

### 9.1 用户偏好与后台限制

“配置 → 偏好设置 → 数据导出”已有四项配置，见[前端偏好定义][preferences]和[后端配置模型][settings]。Worker 在创建写入会话、打开下载文件时读取相关设置。并发和容量由本地存储实例执行，多个 Worker 不共享一个全局计数器。

| 设置 | 配置键 | 默认值 | 范围与行为 |
| --- | --- | --- | --- |
| 文件保留时间 | `exportRetentionDays` | 7 天 | 1–365 天。发布时固化到期时间，修改配置不重算已发布文件的期限 |
| 导出并发 | `exportConcurrency` | 2 | 1–128。申请名额失败时不启动本次查询 |
| 下载并发 | `exportDownloadConcurrency` | 4 | 1–128。通道关闭后归还名额 |
| 存储容量 | `exportStorageCapacityMegaByte` | 10,240 MB | 1–1,048,576 MB。按每 MB 1,024 × 1,024 字节计算 |

后台查询复用 [DmDsUtils.fillRequestConfig][ds-utils]。`taskMaxRecordCount` 默认 -1，`taskMaxResultSetMegaByte` 默认 1,024，`taskMaxColumnMegaByte` 默认 4，`taskMaxElementMegaByte` 默认 1。这些设置中的 -1 表示该项不限制。查询行数超过上限时整条语句失败，不能把已读前 N 行当作完整文件发布。LOB 可按字段限制保留前缀。

数据源 `exportMaxQueryTimeoutSec` 未指定时默认 300 秒。Worker 使用下发的有效超时，正数覆盖单次尝试的查询和转换，非正数不启用这项计时。重试重新计时。Bulk 块大小和清理周期为固定实现参数，不提供偏好选项。

### 9.2 存储契约

| 操作 | 语义 |
| --- | --- |
| `storageType()`、`create()` | 标识后端，检查并发和可用空间，创建独立写入会话 |
| `outputStream()`、`publish()` | 流式写入，成功发布后返回存储类型、键、大小、摘要和到期时间 |
| `abort()`、`close()` | 放弃未发布内容，归还预留空间。已发布文件在结束写入会话时保留 |
| `open()`、`stat()` | 为每次读取打开独立可定位通道，或查询元数据。查询元数据时可省略重新计算摘要 |
| `delete()` | 删除指定对象。本地清理通过 `deleteIfIdle` 跳过仍在读取的文件 |

本地对象键为 `ticket-export/<随机标识>-<到期毫秒时间戳>`。存储层校验键、目录和普通文件类型，拒绝符号链接。写入时预留字节并核对存储配额和文件系统可用空间。配额针对最终文件目录，内部结果和任务包另占磁盘。部署时需给并发查询的中间文件、转换暂存和已发布文件同时留出空间。

### 9.3 过期与恢复

1. 新下载打开文件时立即检查到期时间。定时清理尚未执行也不能继续打开过期文件。已开始的读取持有通道，清理跳过占用中的对象。
2. Worker 启动约 10 秒后首次清理，之后每 **10 分钟**执行一次。扫描本地遗留暂存文件和到期对象，跳过活跃写入者与读取者。键中的到期时间使尚未登记的本地对象也能被回收。
3. Worker 通过 `listExpiredExports` 按本机 WSN、`LOCAL` 和文件 ID 游标分页，每页最多 100 条。Console 将到期的 `READY` 标记为 `EXPIRED`，同时返回此前未完成删除的记录。
4. Worker 删除空闲文件，已不存在也视为清理完成。通过 `reportDeletedExports` 将对应 `EXPIRED` 更新为 `DELETED`。忙碌、删除失败或回执丢失时留待下轮处理。本地清理和数据库状态可能短暂不同步。

### 9.4 后续存储扩展

当前 `ExportStorageType` 仅有 `LOCAL`。接入远程文件系统、S3 或 OSS 时，按存储类型选择实现，已有文件继续按记录中的类型和键读取。新增实现需要定义上传完成后何时可见、分段上传取消、范围读取、容量与并发、过期回收和凭证管理。对象存储可用范围请求实现定位读取。现有清理查询仅覆盖本 Worker 的本地文件，接入共享存储时还需确定清理归属，避免多节点重复处理。

### 9.5 部署与升级建议

- 开放导出入口前，确认平台库已执行文件表和 Bulk 归属迁移，所有参与调度与转发的 Console 及可执行作业的 Worker 都支持相应协议，Worker 已加载对应格式插件。当前不承诺新旧节点混部时的导出行为。
- 分离部署复用现有 RSocket 监听端口。多 Console 还需保证各节点的集群通告地址可互访，内部 HTTP 代理支持流式响应，避免整文件缓冲。各节点应保持时间同步，以便校验签名期限和文件到期时间。
- 本地存储部署应让 Worker 重启后仍可访问原数据目录。替换节点或移除卷之前，需处理保留期内的文件。仅迁移平台数据库不会迁移已发布的文件字节。

## 10. 重试与异常恢复

| 场景 | 当前行为与恢复边界 |
| --- | --- |
| 查询中断或超时 | 导出轮询线程统一请求取消，避免中断与超时同时调用驱动。发出取消后最多再等 5 秒排空当前批次。驱动调用本身可能阻塞，5 秒并非强制终止保证 |
| 转换中断或超时 | 在转换进度回调和发布前协作检查。未发布的输出会被丢弃。若中断发生在发布之后，先上报该语句完成 |
| 继续或终止 | 工单不再提供手动暂停，历史已暂停作业仍可继续或终止。继续执行时重建待执行任务包，已完成语句保留。终止作业不等同于删除已发布文件 |
| 超过并发、配额、物理磁盘不足 | 创建或写入失败时本次尝试失败，按错误策略处理。下载并发用尽时拒绝新读取 |
| 查询失败、结果不完整、转换插件缺失、转换异常 | 不登记可下载文件。关闭写入会话并释放中间结果，尚在写入的查询由结果接收方结束后清理 |
| 语句重试 | `RETRY` 受次数和等待时间约束。每次尝试用新 `batchId`，重新执行 SQL。会话仍忙或仍有未处理结果时不继续重试或跳过 |
| 跳过与失败 | `SKIP` 使该语句没有文件，继续后续语句。`NONE` 或重试耗尽时作业失败，已发布文件按原期限保留 |
| 任务完成回执丢失 | Worker 沿用现有控制消息重试机制。已处理的任务及文件唯一键避免重复登记。控制通道长时间不可用时，上报可能持续等待 |
| Worker 在发布后、上报前崩溃 | 可能留下数据库不可见的本地文件。可按对象键到期清理，当前没有持久化的成功消息补发机制。恢复时不能推断该文件已登记 |
| Bulk 中断、归属迁移、目标不可用 | 终止本次读取，释放连接和读取名额。重新下载时重新定位归属。下载失败不触发 SQL 重跑 |
| Worker 离线或本地盘丢失 | 其他节点不能凭文件键恢复本地字节。需区分暂时离线与文件已缺失，后续下载服务不能仅凭 `READY` 承诺可读 |

重试会重新读取数据源。若数据在两次尝试之间发生变化，结果内容可能不同。幂等约束保证同一批次不会重复登记，不保证跨批次的查询结果一致。

## 11. 用户操作与下载接口

### 11.1 页面行为

- [创建页][ticket-create]的执行变更和数据导出共用 SQL 编辑器，切换用途保留草稿。文件选择仅在数据导入时出现。默认“执行变更”。三种用途的实例选择区统一显示“目标”。执行变更和数据导出的编辑器标题均为“SQL”。选择“数据导出”后，悬停在 SQL 标题旁的问号上时显示“仅支持只读 SELECT，每条语句生成一个文件。”导出格式放在 SQL 标题旁，默认 CSV。切回“执行变更”后保留选择但不提交格式。创建相似行内工单时带回原用途和格式，允许修改并重新审批。
- [数据查询页表右键菜单][table-list]在“编辑数据”下方新增“导出数据”（`MENU_BROWSE_TABLE_EXPORT`），由 [DmHomeController][home-controller] 按发起工单权限（`RDP_WORKER_ORDER_REQUEST`）与数据源白名单（MySQL、PostgreSQL、SQLServer、Oracle 及其兼容方言）下发。点击后在新浏览器标签页打开 `/ticket_create` 并自动选中目标实例与所属库/Schema，工单用途设为“数据导出”（默认 CSV）、标题保持默认、需求描述预填为 `导出 <表名> 数据`，SQL 编辑器按对应方言定界符与转义规则预填带 Schema 前缀的 `SELECT * FROM <schema>.<table>;`（辅助逻辑见[tableExportPrefill.js][table-export-prefill]）。
- [内置审批和确认页][ticket-detail]展示已保存的用途及格式。导出隐藏手动完成和整单事务。普通执行选项保持原样。
- [外部审批][query-handler]在 `QueryForm.ticketTitle` 开头加上用途，例如 `[数据导出 · XLSX · 主账号执行] 月报`。飞书、钉钉、企业微信沿用现有标题字段与模板，SQL 预览仍独立限制为 4000 个字符，超长时附截断说明。

- [工单详情页][ticket-detail]的执行步骤已接入整单与逐条实时进度和导出结果展示（辅助逻辑见[autoExecProgress.js][ticket-progress]）：
  - 执行区域展示整单任务完成/跳过/失败计数及当前执行语句的序号、阶段（`执行中` / `查询中` / `转换中` / `正在发布文件`）和处理量；仅在非估算正总量且非发布阶段时显示百分比进度条，零总量不计百分比，估算总量超限时展示实际处理量而不截断、不显示超过 100%。作业处于 `EXECUTING` / `PAUSING` 时自动按 2 秒轮询刷新，并通过请求序号防旧响应覆盖，进度查询失败不弹窗阻断页面。
  - 导出工单按任务逐条展示结果文件元数据（文件名、格式、行数、大小、过期时间与 `已生成` / `已过期` / `已删除` 状态），后续语句失败或跳过时仍保留先前已生成文件状态；非申请人查看时展示“仅工单申请人可下载导出文件”提示。
  - 仅在服务端返回 `downloadable = true` 时在对应语句操作列渲染指向 `GET /api/entry/approval/downloadAutoExecExportFile?fileId=<id>&ticketId=<id>` 的原生 `<a>` 下载链接；同源左键点击通过临时隐藏 `<iframe>` 发起同一次受保护 `GET` 请求，服务端返回 `200` 附件时直接由浏览器原生流式下载（不在前端聚合成 Blob），返回 `403` / `404` / `410` / `502` / `503` 本地化 JSON 错误时在页面直接提示原因并在过期、删除、不存在、无权限或节点不可用时自动刷新执行与文件状态，`401` 时跳转登录；已过期、已删除、跳过、失败及无权限任务均不显示下载链接。

### 11.2 服务边界与接口契约

进度查询、文件列表查询、下载授权、受保护 HTTP 文件下载及工单详情页前端联动已在第 11–14 步落地。

| 操作 | 接口与请求 | 返回及约束 |
| --- | --- | --- |
| 查询进度（已实现） | `POST /api/entry/approval/queryAutoExecProgress`（`DmTicketFO`） | 校验 `RDP_WORKER_ORDER_READ` 及工单查看权，返回 `DmAutoExecProgressVO`（`jobId`、`jobStatus`、任务状态计数及当前语句快照 `currentTask`）。非运行态或心跳未知不调用 Worker；Worker 不可达或快照落后于已终态任务时回退持久化状态 |
| 查询文件（已实现） | `POST /api/entry/approval/queryAutoExecExportFiles`（`DmTicketFO`） | 校验 `RDP_WORKER_ORDER_READ` 及工单查看权，返回 `DmAutoExecExportFileListVO`（`canDownload` 及按 `exec_order` 排序的 `DmAutoExecExportFileVO`）。按当前时间将已到期 `READY` 折算为 `EXPIRED`，仅申请人且有效 `READY` 时 `downloadable = true`，不返回内部键、Worker 标识或存储路径 |
| 下载授权（已实现） | `ApprovalControlService.authorizeExportFileDownload(puid, uid, ticketId, fileId)` | 由文件反查任务、作业、工单，先校验主账号归属、`ticketId` 一致性与导出用途（不匹配统一报不存在，避免跨租户探测），再校验申请人 `ownerUid`、状态和到期时间，返回仅限服务端使用的 `AuthorizedExportFile` |
| 下载文件（已实现） | `GET /api/entry/approval/downloadAutoExecExportFile?fileId=<id>[&ticketId=<id>]` | 复用现有登录会话 Cookie 鉴权与 `RDP_WORKER_ORDER_READ`（`HIGH`），先经 `authorizeExportFileDownload` 复核工单归属、申请人、状态和有效期，再经 `ConsoleBulkFileRouter` 流式写出文件；不接受 URL 长期凭证，不暴露内部存储键或路径 |

下载使用浏览器可直接访问的受保护 `GET` 链接，复用 Console 现有的 `HttpOnly` 会话 Cookie（`dm_session_token`），无需将长期凭证放入 URL。切换账号、转发链接或篡改文件 ID / 工单 ID 后，服务端均重新鉴权校验。

### 11.3 HTTP 响应与取消

以下行为已在 [TicketExportDownloadService][download-service] 中实现：

1. 入口 Console 授权通过后从 `AuthorizedExportFile` 取得 WSN、文件键、已登记文件大小和安全文件名。首期按完整文件读取，显式传入 `BulkFileReadRequest(fileKey, 0, expectedBytes)`。
2. 响应头按 RFC 5987 设置 `Content-Disposition: attachment`（剔除文件名中的控制及路径字符），`Content-Type` 对 CSV/SQL/JSON 附带 `charset=UTF-8`、对 XLSX 使用原始二进制 MIME，同时返回 `Content-Length`、`Cache-Control: private, no-store, no-cache, must-revalidate`、`Pragma: no-cache` 和 `X-Content-Type-Options: nosniff`。HTTP/1.x 响应附加 `Connection: close`，确保中途截断时立即断开连接，避免 keep-alive 客户端或代理挂起。
3. 使用独立有界异步线程池与并发信号量（单 Console 上限 16，空闲核心线程自动回收，关闭时 `shutdownNow` 中断活跃写出）。通过 `WebAsyncTask` 和 `Flux.toStream(1)` 按响应端消费节奏流式写出，不在 Console 聚合完整文件，也不要求前端将完整响应加载为 Blob；`WebSessionInterceptor` 对 `DispatcherType.ASYNC` 完成派发跳过重复鉴权。
4. 采用 1 块（≤ 64 KiB）前瞻缓冲：首块写出前发生权限拒绝（403）、文件过期或已删除（410）、文件不存在（404）、并发繁忙（503）或节点不可用（502）时，返回无附件头、无内部键泄漏的本地化 JSON 错误；响应头已提交后发生上游异常、缺少结束帧或字节数不足时，仅记日志与失败审计并中止传输，不在文件末尾追加 JSON 错误，也不刷出未确认结束的末块。
5. 浏览器断开触发响应写出 `IOException` 后立即退出流并关闭 `Stream`，取消上游 `Flux` 订阅（跨节点场景同步关闭内部 HTTP 转发请求并取消 Bulk RSocket 读取）并归还并发名额。通过 `RdpOpAuditService` 记录 `DOWNLOAD_QUERY_RESULT` / `DATA_EXPORT` 高危审计（含实际下载人、工单 ID、业务 ID、作业/任务/序号、文件 ID、文件名、格式、预期与已写出字节数、行数、耗时、传输结果和错误码），结果枚举显式区分服务端写出完成（`SERVER_WRITE_COMPLETED`）、客户端断开（`CLIENT_DISCONNECTED`）、失败（`FAILED`）、无权拒绝（`DENIED`）和并发繁忙拒绝（`REJECTED_BUSY`），不将服务端写出完成等同于浏览器本地落盘成功。

## 12. 实施与维护

### 实施进度

步骤 01–14 对应已完成的实施顺序。第 13 步的页面接入已随第 10 步实现，保留原编号便于跟踪。

| 步骤 | 状态 | 交付边界 |
| --- | --- | --- |
| 01 | 已实现 | 独立 Bulk RSocket 连接、注册、心跳、重连及释放 |
| 02 | 已实现 | 通用文件请求、64 KiB 分块、背压、取消及范围读取 |
| 03 | 已实现 | Alone 本地调用、分离部署、跨 Console 代次校验和签名转发 |
| 04 | 已实现 | 文件表、唯一键、状态、DAL 和合并后的 Flyway 迁移 |
| 05 | 已实现 | `ExportStorage`、`LOCAL` 本地写入、发布、读取及删除 |
| 06 | 已实现 | 四项偏好配置、配额、过期回收和异常清理 |
| 07 | 已实现 | 后台结果限制、`fileOnly`、类型化落盘及查询取消 |
| 08 | 已实现 | SQL、CSV、JSON、Excel 四种流式转换及脱敏 SPI，支持 MySQL 位串和 PostgreSQL 原生数组文本回导 |
| 09 | 已实现 | 格式随工单下发、只读打包、Worker 执行、普通 SQL 与导出的通用进度快照、完整性校验和文件登记 |
| 10 | 已实现 | 明确工单用途和格式，统一行内与附件只读校验，内置与外部审批展示，限制导出确认方式 |
| 11 | 已实现 | Console 汇总进度和文件列表（`queryAutoExecProgress` / `queryAutoExecExportFiles`），按工单及申请人校验下载权限（后端可调用） |
| 12 | 已实现 | 受保护的 HTTP 下载（`GET /api/entry/approval/downloadAutoExecExportFile`）、有界异步流式写出、断开取消、提交前后错误处理和下载审计（后端可调用） |
| 13 | 已并入第 10 步 | 工单申请页在 SQL 旁选择格式，审批、确认及详情页展示导出用途和格式 |
| 14 | 已实现 | 工单详情页逐条进度、导出文件状态、浏览器原生下载链接与中英文国际化（页面已接通） |
| 15 | 待验证 | 三种部署模式端到端联调，确认权限、异常恢复、慢下载、大文件资源占用及升级行为 |

### 验证边界

- 创建页按[工单创建](../../skills/verify-clouddm/features/workflow/ticket-create.md)和[工单编辑](../../skills/verify-clouddm/features/workflow/ticket-upload.md)核对只读说明的悬停显示和移出隐藏、默认 CSV、格式切换、草稿保留以及桌面和窄屏下的编辑器布局。
- 回导工单的验收范围见 [数据导入工单](../../skills/verify-clouddm/features/workflow/ticket-import.md)。核对字段映射、源草稿清理、审批下载文件、长行和 CRLF。检查跨表 SQL 导出使用占位表名、Excel 超长文本截断并带有批注。逐条比对执行任务与 SQL 附件，回读嵌套 JSON、Excel 日期与百分比，核对按行分批时文件内重复主键导致的事务回滚。

- 以下是旧版参数化导入的历史结果。当前 SQL 附件流程需单独验收。此前在隔离环境通过真实审批和执行接口验证 MySQL 8.0.44 的 180 列、PostgreSQL 16.16 的 174 列。每种格式均下载导出原件并上传至导入工单，执行后逐行逐列核对。每表两行样本，排除空间类型和对应数组。另测 64 位位串、非默认数组下标、多维数组、空值和旧文件的 84 个数组列。新 SQL 原件还通过数据库客户端独立回放。该结果不覆盖大批量导入、并发提交或外部审批平台。

- 已使用 MySQL 和 PostgreSQL 解析器验证行内和附件的多句准入、混合写入、锁定查询、非豁免函数、空脚本及强制提交。使用隔离数据验证了创建和审批页面、相似工单预填，以及中英文外部审批表单生成。真实账号、附件上传和外部审批平台联调仍待验证。
- 已在进程内验证通用进度 RPC 的注册、分发和两端序列化，覆盖空快照、未知总量、准确零值、估算为零和实际值超过估算的处理。已在受控场景验证普通 DML 影响行数累加、导出阶段切换和尝试结束后清空快照。
- 已验证 Worker 在 MySQL 8.4、PostgreSQL 17 上的多语句导出、四种格式、超限和超时。通过受控场景检查了空结果、进度、重试、容量限制、转换失败、结果不完整和临时文件释放。
- Console 进度汇总、导出文件列表与下载授权已通过模拟 DAL 和 RPC 验证，覆盖准确总量、零总量、未知总量、超估算值、RPC 异常/过期快照/心跳超时回退、非运行态跳过 RPC、文件实时过期折算、仅申请人可下载、审批人/执行人/主账号访问他人导出工单拒绝、跨租户与篡改 `ticketId` 拒绝，以及控制器工单访问校验。真实 MySQL 下新增 Mapper SQL 执行、实网 RSocket 进度拉取及页面联动仍待部署环境验证。
- Console 受保护 HTTP 下载已通过内嵌 Tomcat、真实 RSocket 与双 Console 转发的进程内集成测试验证，覆盖多分块 CSV、单块 XLSX 二进制 MIME、0 字节 SQL、提交前 403/410/404/503/502 JSON 错误（无附件头且不泄漏内部文件键）、提交后 JSON 流中途截断立即断连且不追加 JSON 错误文本、浏览器断开取消上游 Bulk 与跨 Console 转发流、并发名额耗尽 503 拒绝、`WebSessionInterceptor` 对 `DispatcherType.ASYNC` 跳过重复鉴权，以及 `RdpOpAuditService` 下载审计载荷。
- 前端工单详情页逐条进度、文件状态、原生下载链接、隐藏 `<iframe>` 错误反馈及中英文国际化已通过 ESLint、硬编码中文及双语词典校验、进度格式化与下载错误解析边界校验（零总量、准确百分比、估算超限、回退态、下载 URL 构造及 401/403/404/410/502/503 错误解析）、前端既有单测及 `package/all_build.sh web` 全量打包验证。真实浏览器原生下载交互、多分辨率页面渲染检查、真实登录态 Cookie 与反向代理转发以及三种部署模式端到端联调仍待第 15 步验证。
- 数据查询页表右键“导出数据”菜单顺序、MySQL/PostgreSQL/SQLServer/Oracle 及兼容方言过滤、无 `RDP_WORKER_ORDER_REQUEST` 权限隐藏、带 Schema 前缀的方言 `SELECT` 构造与定界符转义及路由参数解析已通过后端与前端单元测试验证；真实浏览器新标签页打开与多数据库预填联调待在部署环境确认。
- 中间结果文件 64 KiB 读写缓冲与流式编码缓冲区复用已通过单元测试验证，覆盖混合类型跨 64 KiB 边界往返、跨边界行头/流长度回填、内存与落盘溢出后的 `discardRow` 截断、大 LOB 截断标志回填、`fileLimit` 溢出检查、追加模式，以及 35 万行读写吞吐验证；真实 SQL Server 等大数据量端到端导出仍待部署环境实测确认。
- Console 打包身份、审计传参、非只读拒绝、文件登记和重复上报已使用模拟依赖验证。完整审批流程、真实数据库登记与浏览器下载仍需在部署环境联调。其他数据源需按其游标、取消能力、类型和方言分别确认。
- 长期复测流程维护在 `tests/`。现有入口包括[偏好设置][test-settings]、[从查询提交工单][test-submit]、[工单详情][test-detail]和[相似工单][test-similar]。

### 同步更新约定

每次落地一个步骤时，在同一变更中更新本文。调整已实现步骤时也按此约定处理。

1. 先核对受影响的设计决策、数据结构、状态、接口、配置和图示，按实际实现修订对应章节。变更涉及身份、脱敏或下载权限时同步更新第 4 节。
2. 更新文首进度和实施表。部分完成时列明剩余工作，区分后端可调用、页面已接通和端到端已验证三种范围。
3. 更新验证边界和相关代码或长期复测链接。一次性运行日志、测试输出和临时脚本不写入设计文档。
4. 若实现调整了原方案，写明新的约定、原因及兼容影响，移除过时描述。未来扩展只在接入并验证后改为已实现。

[validator]: ../../backend/clouddm-platform/cgdm-console/src/main/java/com/clougence/clouddm/console/web/component/analysis/ExportQueryValidator.java
[query-handler]: ../../backend/clouddm-platform/cgdm-console/src/main/java/com/clougence/clouddm/console/web/component/approval/handler/QueryApprovalHandler.java
[ticket-create]: ../../frontend/src/views/ticket/ticket.vue
[ticket-detail]: ../../frontend/src/views/ticket/ticketDetail.vue
[ticket-progress]: ../../frontend/src/views/ticket/autoExecProgress.js
[table-export-prefill]: ../../frontend/src/views/ticket/tableExportPrefill.js
[table-list]: ../../frontend/src/views/sql/components/TableList.vue
[home-controller]: ../../backend/clouddm-platform/cgdm-console/src/main/java/com/clougence/clouddm/console/web/controller/system/DmHomeController.java
[test-similar]: ../../tests/frontend/ticket/create_similar_ticket.md
[approval-controller]: ../../backend/clouddm-platform/cgdm-console/src/main/java/com/clougence/clouddm/console/web/controller/approval/ApprovalController.java
[approval]: ../../backend/clouddm-platform/cgdm-console/src/main/java/com/clougence/clouddm/console/web/service/approval/ApprovalControlServiceImpl.java
[download-service]: ../../backend/clouddm-platform/cgdm-console/src/main/java/com/clougence/clouddm/console/web/service/approval/TicketExportDownloadService.java
[job-service]: ../../backend/clouddm-platform/cgdm-console/src/main/java/com/clougence/clouddm/console/web/component/execute/impl/AutoExecServiceImpl.java
[job]: ../../backend/clouddm-platform/cgdm-sidecar/src/main/java/com/clougence/clouddm/worker/component/autoexec/AutoExecJob.java
[export]: ../../backend/clouddm-platform/cgdm-sidecar/src/main/java/com/clougence/clouddm/worker/component/autoexec/AutoExecExport.java
[session]: ../../backend/clouddm-platform/cgdm-sidecar/src/main/java/com/clougence/clouddm/worker/component/session/SessionAgent.java
[rows]: ../../backend/clouddm-platform/cgdm-sidecar/src/main/java/com/clougence/clouddm/worker/component/session/result/FileOnlyResultSetRowsBuild.java
[result-out]: ../../backend/clouddm-platform/cgdm-components/cg-com-results-file/src/main/java/com/clougence/clouddm/component/resultfile/FileResultSetOutputStream.java
[result-in]: ../../backend/clouddm-platform/cgdm-components/cg-com-results-file/src/main/java/com/clougence/clouddm/component/resultfile/FileResultSetInputStream.java
[converters]: ../../backend/clouddm-plugins/clouddm-features/plus-file-convert/src/main/java/com/clougence/clouddm/file/convert
[storage]: ../../backend/clouddm-platform/cgdm-sidecar/src/main/java/com/clougence/clouddm/worker/component/autoexec/storage
[report]: ../../backend/clouddm-platform/cgdm-console/src/main/java/com/clougence/clouddm/console/web/provider/ExecJobRServiceProvider.java
[rpc]: ../../backend/clouddm-utils/cg-rpc/src/main/java/com/clougence/clouddm/comm
[router]: ../../backend/clouddm-platform/cgdm-console/src/main/java/com/clougence/clouddm/console/web/component/cluster/ConsoleBulkFileRouter.java
[auto-rpc]: ../../backend/clouddm-platform/cgdm-api/src/main/java/com/clougence/clouddm/api/sidecar/autoexec/AutoExecRService.java
[progress]: ../../backend/clouddm-platform/cgdm-api/src/main/java/com/clougence/clouddm/api/sidecar/autoexec/AutoExecProgress.java
[migration]: ../../backend/clouddm-boot/boot-initialization/src/main/java/com/clougence/clouddm/init/component/scripts/V202612170001__bulk_connection_owner.java
[file-do]: ../../backend/clouddm-platform/cgdm-dao/src/main/java/com/clougence/clouddm/platform/dal/model/execution/DmExecAutoTaskFileDO.java
[file-mapper]: ../../backend/clouddm-platform/cgdm-dao/src/main/resources/mybatis/mapper/DmExecAutoTaskFileMapper.xml
[format]: ../../backend/clouddm-platform/cgdm-api/src/main/java/com/clougence/clouddm/api/console/autoexec/ExportFormat.java
[preferences]: ../../frontend/src/views/system/preferenceConfig.js
[settings]: ../../backend/clouddm-platform/cgdm-api/src/main/java/com/clougence/clouddm/api/console/autoexec/ExportSettings.java
[ds-utils]: ../../backend/clouddm-platform/cgdm-console/src/main/java/com/clougence/clouddm/console/web/util/DmDsUtils.java
[test-settings]: ../../tests/frontend/system/query_result_cache_capacity.md
[test-submit]: ../../tests/frontend/sql/ticket_submit_from_query.md
[test-detail]: ../../tests/frontend/ticket/ticket_detail.md
