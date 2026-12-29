# Snowflake 能力与验收矩阵

基线说明、环境组合（`E1`/`E2`）与 `F1`–`F6` 样本定义见 [README.md](README.md)。

**产品验收总体状态：PARTIAL（Step 1–9 进行中：已完成驱动/三认证/会话/事务/取消/全类型/零 Credit 元数据与 `GET_DDL`、ANTLR4 词法语法/拆句/改写/补全/前端格式化、内置函数目录/行为分析防绕过/审核安全域、列血缘与原生 `EXPLAIN USING JSON`、带唯一性守卫的数据编辑与全类型 SQL 导出回放、以及前端 Snowflake 图标、连接表单细节/单行 PEM 粘贴修复与全量国际化收口，Console/Sidecar 端到端 `@Browser` 复测与发布包校验留待 Step 10）。**

## 状态定义

| 状态 | 使用条件 |
| --- | --- |
| `PASS` | 已在明确组合、代码与制品版本上执行，约定断言全部满足；产品能力须具备产品链路证据 |
| `PARTIAL` | 已执行且仅部分路径通过，逐项写明未覆盖或失败场景 |
| `FAIL` | 已执行并观察到不符合预期的结果 |
| `NOT RUN` | 尚未执行；类存在或仅编译通过不能代替 |
| `BLOCKED` | 缺少环境、账号、权限或前置条件，并写明解除条件 |
| `UNSUPPORTED` | 已确认目标数据库/驱动不提供该能力并给出依据 |

## 核心验收矩阵（首期目标：Phase 1 + Phase 2 + 保守数据编辑/导出）

| ID | 能力 / 产品入口 | 实现位置 | 样本、角色与可观察断言 | 计划步骤 | E1 / E2 |
| --- | --- | --- | --- | --- | --- |
| SF-001 | 产品/云平台标识与 Schema 类型 | `DeployTypes`、`DataSourceType`、`DsType`、`adapter/snowflake`、`datasourceDeploy.js` | `INDEPENDENT_CLOUD_PLATFORM` 与 AWS/Azure/GCP 并列展示，Snowflake 仅出现在独立云平台且不影响存量数据源；Snowflake 类型完整无伪映射 | Step 1 | NOT RUN / NOT RUN |
| SF-002 | 驱动发现、下载与隔离加载 | `ds-snowflake/drivers.xml`、`SfDsFactory` | `Snowflake JDBC`（3.24+/4.x）在线下载与离线包 `files.idx` 加载成功，无 ClassLoader 冲突 | Step 2、10 | NOT RUN / NOT RUN |
| SF-003 | 新增/编辑/测试连接与多认证 | `SfConfig`、`SfConfigSpi`、`SfSerializationSpi`、`SfDsFactory` | PAT、Key-Pair（内存私钥不落盘）、账号密码往返一致；错误凭据/未授权角色/无网络策略报错清晰；日志与 URL 无凭据泄露 | Step 2 | PARTIAL / PARTIAL |
| SF-004 | JDK 17+ Arrow/JSON 与超时/TLS/SSH | `setenv.sh`、`SfDsFactory` | 发行包 `--add-opens` 下 Arrow 正常，未开启时 `AUTO`/`JSON` 自动兼容；`loginTimeout`/`networkTimeout`/`STATEMENT_TIMEOUT_IN_SECONDS` 单位正确；失败释放连接 | Step 1、2 | PARTIAL / PARTIAL |
| SF-005 | 多级上下文（Database/Schema/Warehouse/Role） | `SfHooks`、`SfSupportSpi`、`SfMetaService` | 连接内切换 `USE DATABASE` / `USE SCHEMA` 生效并回读一致；无 Warehouse 时 `SELECT 1`/元数据可用、普通表查询报错清晰 | Step 3 | PARTIAL / PARTIAL |
| SF-006 | 事务边界、隔离级别与只读声明 | `SfSession`、`SfHooks`、`SfSupportSpi` | 仅声明 `READ COMMITTED`；`autoCommit` 提交/回滚生效；DDL 隐式提交后事务状态复位；`supportChangeReadOnly=No` 与 UI 一致 | Step 3 | PARTIAL / NOT RUN |
| SF-007 | 精确取消、断网防计费与资源释放 | `SfSession`、`SfHooks` | F6 双会话取消 `SYSTEM$WAIT(30)` 仅中止目标查询；重复/迟到取消收敛；`ABORT_DETACHED_QUERY=TRUE` 生效；断网/中止释放连接与 Statement | Step 3 | PARTIAL / NOT RUN |
| SF-008 | 全数据类型查询与精度往返 | `SfColReader`、`SfTypes` | F3 全类型读取无精度/时区截断（`NUMBER(38,0)`、`TIMESTAMP_TZ/LTZ/NTZ(9)`、`VARIANT`/`OBJECT`/`ARRAY`/`BINARY`/`GEOGRAPHY`/`GEOMETRY`/`VECTOR`/`NULL`） | Step 3 | PARTIAL / NOT RUN |
| SF-009 | 手写 DDL 自动刷新对象树 | `SfSession` (`ResultPhaseType.MetadataChanged`) | 在工作台执行已支持 `CREATE`/`ALTER`/`DROP`/`UNDROP`，确认生效后自动刷新对象树与详情；失败/未知结果不误刷 | Step 3、10 | PARTIAL / NOT RUN |
| SF-010 | Cloud Services 零 Credit 对象树与权限过滤 | `SfMetaProviderDm`、`SfUmiServiceDm`、`SfDsBrowseSpi` | F2/F4；全 `SHOW` 采集且支持 10,000 行翻页；挂起 Warehouse 仍可浏览 6 类对象；跨库/跨 Schema 同名与引号名不串；RO 受限可见性准确 | Step 4 | PARTIAL / PARTIAL |
| SF-011 | 列、约束元数据与原生 `GET_DDL` | `SfMetaProviderDm`、`SfMetaService` | F1/F2/F4；`SHOW COLUMNS` JSON 精度/自增/虚拟列准确；复合 PK/UK/FK 顺序与三段式归属正确；重载函数/过程签名与 `GET_DDL` 回放等价 | Step 4 | PARTIAL / PARTIAL |
| SF-012 | SQL 拆句与语言服务（补全/校验/格式化） | `sql-snowflake`、`SfLanguageSpi`、`sqlFormat.js` | F5；`$$...$$`、`BEGIN...END`、`//` 与嵌套 `/* */` 不误切；Unicode/UTF-16 位置准确；3 级授权补全；`sql-formatter` 保留语义可撤销 | Step 5 | PARTIAL / PARTIAL |
| SF-013 | 查询限制与 Explain 改写 | `SfRewriteSpi` | F5；保留已有更小 `TOP`/`LIMIT`/`FETCH FIRST`；兼容 CTE/集合/`QUALIFY`；不改写 `SHOW`/`COPY`/`CALL`/`SELECT INTO`；正确改写 `EXPLAIN USING JSON` | Step 5 | PARTIAL / PARTIAL |
| SF-014 | 内置函数与高危管理函数管控 | `SnowflakeVersion`、`SfResourceRegistry`、`SfSysObjectRegistrySpi` | 覆盖版本边界、未知版本、普通内置函数豁免、UDF/限定名/引号名鉴权、`SYSTEM$*` 管理函数不豁免 | Step 6 | PARTIAL / PARTIAL |
| SF-015 | SQL 行为分析与权限防绕过 | `SfBehaviorAnalysisSpi` | F5；普通只读账号不能经别名、子查询、`db..tbl`、跨库、`MERGE`、`CLONE` 源表、`COPY INTO` 双向、`PUT/GET/REMOVE`、`CALL` 绕过；动态 SQL `EXECUTE IMMEDIATE` 不放行 | Step 6 | PARTIAL / PARTIAL |
| SF-016 | SQL 审核规则与安全域 | `SfSecDomainResolveSpi`、`SfSecRulesSupportSpi` | F5；`Catalog`/`Schema`/`Table`/`View`/`Materialized` 范围匹配与内置规则命中/阻断生效；不可解析语句不自动通过 | Step 6 | PARTIAL / PARTIAL |
| SF-017 | 列血缘与敏感脱敏防绕过 | `SfLineageAnalysisSpi` | F5；别名、JOIN、CTE、`SELECT *`、`EXCLUDE/RENAME`、视图边界、`col:path`、`LATERAL FLATTEN` 正确溯源；`RESULT_SCAN` 等未知来源不解除脱敏 | Step 7 | PARTIAL / PARTIAL |
| SF-018 | 原生 `EXPLAIN USING JSON` 执行计划 | `SfExplainPlanSpi`、`SfSession` | 正确解析 `GlobalStats` 与 `Operations` 算子树；不执行原写入；并发不串；无权限或不可解释明确区分 `STATEMENT` 降级与未知估算 | Step 7 | PARTIAL / PARTIAL |
| SF-019 | 工单与 CI/CD 变更流 | 公共工单链路 + `sql-snowflake` | F1/F5；提交 → 审核 → 执行计划 → 执行 → 结果闭环；DDL 隐式提交边界清晰 | Step 7、10 | NOT RUN / NOT RUN |
| SF-020 | 表数据浏览与安全编辑（原子唯一性守卫 CRUD） | `SfDataEditorSpi`、`SfDataEditorUtils` | F1/F3；Standard/Transient/Temporary 表支持完整 `INSERT`/`UPDATE`/`DELETE`（含 `PARSE_JSON` `INSERT...SELECT`），`UPDATE`/`DELETE` 自动附加同快照 `(SELECT COUNT(*) ...) = 1` 守卫拦截重复行；Hybrid 表直走强制主键；视图/外部表/无精确可比列只读 | Step 8 | PARTIAL / PARTIAL |
| SF-021 | 数据导出与 SQL 回放 | `SnowflakeValueHandler`、`SqlFileFormatConvert` | F1/F3；流式导出不绕过脱敏、不截断冒充全量；导出 SQL（含半结构化与二进制）可在隔离表等价回放 | Step 8 | PARTIAL / PARTIAL |
| SF-022 | 前端图标、表单、国际化与 Web 构建 | `snowflake.svg`、`CustomIcon`、`CCDataSourceIcon`、`UiFormField`、`SfConfigSpi`、`locales/` | 中英文无缺失、桌面与窄屏正常、`npm run lint` / `check-i18n` / `test:unit` / `all_build.sh web` 全绿，无假按钮 | Step 1、9、10 | PARTIAL / PARTIAL |
| SF-023 | 端到端 `@Browser` 复测与发布包/离线驱动 | `tests/frontend/datasource/snowflake_datasource.md`、`package/` | 完整用户流程通过；`build-offline-drivers.sh` 与 `package.sh --build` 校验通过；安装重启配置可恢复 | Step 10 | NOT RUN / NOT RUN |

## 明确暂不纳入首期的边界项目

| ID | 项目 | 边界说明与后续计划 | 状态 |
| --- | --- | --- | --- |
| SF-024 | 可视化建表/改表弹窗（`TableEditorUiPanelFactory` / `ConvertTableDDLSpi`） | 首期通过 SQL 工作台手写 DDL（含自动刷新对象树）与建表模板支持；图形化结构编辑器纳入 Phase 3 | Phase 3 |
| SF-025 | Standard Table 重复行/无精确标量列编辑边界 | Snowflake 普通表 PK/UK 默认 `NOT ENFORCED`；表数据编辑器通过同快照 `COUNT(*) = 1` 守卫防止误改/误删重复行，重复行改删与纯半结构化/浮点无标量列表需走 SQL 控制台 | 产品设计边界 |
| SF-026 | Snowflake 专属扩展对象进入对象树（`Stage`、`Stream`、`Task`、`Pipe`、`Dynamic Table`、`File Format`、`Warehouse`） | 首期在 SQL 工作台执行、行为分析与审核链路支持；进入对象树涉及扩展 `UmiTypes`，纳入 Phase 3 评估 | Phase 3 |
| SF-027 | `externalbrowser` / OAuth SSO 交互式认证 | 服务端/Sidecar 无本地交互式浏览器回调，不纳入首期 | UNSUPPORTED（首期） |
| SF-028 | 存量数据源归入 `INDEPENDENT_CLOUD_PLATFORM`（如 MongoDB / ClickHouse / TiDB） | 本次按决策仅新增该部署分类并挂接 Snowflake，不动存量数据源 | 本次不涉及 |

## 执行证据记录

- **Step 2 驱动/配置/连接探针（SF-003 / SF-004，`PARTIAL`）**
  - **版本**：Snowflake 服务端 `10.44.109`；驱动 `net.snowflake:snowflake-jdbc:4.4.2`；`:sql-snowflake:build`、`:ds-snowflake:build`、`:ds-snowflake:customFatJar` 通过（产物未打入 `snowflake-jdbc` 与 `cgdm-share-libs`）。
  - **已通过断言**：
    - `SfConfig` / `SfConfigSpi` / `SfSerializationSpi` 往返一致，`PAT` / `KEY_PAIR` 字段互斥清理正常，反序列化失败报错不含密钥原文。
    - `SfDsFactory` 拦截 URL 内嵌 `user:pass@`、URL 查询参数、`customUrl + SSH`、非法 Base64 私钥。
    - 实库直连：`PAT`（`CDM_TEST_RO` / `CDM_TEST_RO_ROLE`）与 `PASSWORD`（`CDM_TEST_PWD` / `CDM_TEST_RW_ROLE`）连接并读取 250 行均通过（613ms–2312ms，无 IMDS 阻塞）；无效 PAT、错误密码、未授权角色均返回明确错误。
    - JDK 17+ `resultFormat=AUTO` 双模式：未加 `--add-opens` 时会话 `JDBC_QUERY_RESULT_FORMAT=JSON` 通过；加 `--add-opens=java.base/java.nio=ALL-UNNAMED` 时会话 `JDBC_QUERY_RESULT_FORMAT=ARROW` 通过；会话 `ABORT_DETACHED_QUERY=true`、`STATEMENT_TIMEOUT_IN_SECONDS=60` 回读一致。
  - **未覆盖项（留待后续补齐）**：`KEY_PAIR` 实库连接（已修复 `private_key_base64` PEM 编码并通过 BouncyCastle 解析，待提供加密私钥口令完成实库登录）、SSH 隧道建连、Console/Sidecar 完整产品链路新增/编辑/测试连接（Step 10 端到端验收）。
  - **清理结果**：仅执行只读 `SELECT` 与 `SHOW PARAMETERS`，未写入测试库数据。
- **Step 3 会话生命周期与全类型读取探针（SF-005 ～ SF-009，`PARTIAL`）**
  - **版本**：Snowflake 服务端 `10.44.109`；驱动 `net.snowflake:snowflake-jdbc:4.4.2`；`:ds-snowflake:build`、`:ds-snowflake:customFatJar` 通过（`ds-snowflake-lib.jar` 617K，未打入驱动或 Arrow 类）。
  - **已通过断言（`ARROW` 与 `JSON` 双模式）**：
    - `SfSupportSpi` / `SfSessionSpi` 契约准确：默认隔离级别归一化为 `READ_COMMITTED`、`readOnly` 强制为 `false`，尝试设置 `SERIALIZABLE` 或 `readOnly=true` 明确抛 `ThirdPartyApiException` 拒绝。
    - 无 Warehouse 会话（`CDM_TEST_RO`）：`SfMetaService.testConnect()`、`getVersion()`（`10.44.109`）、`getCurrentCatalog()`、`getCurrentSchema()`、`getSqlParserParameters()` 均经 Cloud Services 正常通过。
    - 全类型精度读取（`SfColReader` + `SfTimeValueFetcher` + `SfTimestampWithZoneValueFetcher`）：`NUMBER(38,0)`、`NUMBER(18,6)`、`DECFLOAT`、`FLOAT`、`BOOLEAN`、`VARCHAR`、`BINARY`（`getBytes`，避开驱动不支持的 `getBinaryStream`）、`DATE`、`TIME(9)`（完整纳秒 `12:34:56.123456789`）、`TIMESTAMP_NTZ(9)`、`TIMESTAMP_LTZ(9)`（含会话偏移 `-07:00` 与纳秒）、`TIMESTAMP_TZ(9)`（含 `+08:00` 与纳秒）、`VARIANT`/`OBJECT`/`ARRAY`/`GEOGRAPHY`/`GEOMETRY`/`VECTOR(FLOAT, 3)`（安全映射厂商 JDBC 码 `50003` 为 `JDBCType.OTHER`）及 `NULL` 均在 Arrow / JSON 双模式下通过。
    - 事务与 DDL 隐式提交（`CDM_TEST_PWD` 临时表）：`autoCommit=false` 下 `rollback()`、`commit()` 状态一致；未提交 `INSERT` 后执行 `ALTER TABLE` 触发隐式提交并复位 `hasUnCommitted=false`；在线 `CREATE`/`ALTER` 发出 `ResultPhaseType.MetadataChanged`，失败 DDL 与 `EXPLAIN` 不误发。
    - 双会话精确取消（`F6`）：`Session A` 执行 `CALL SYSTEM$WAIT(20)` 期间，`Session B` 执行 `SELECT 100` 不受影响；`Session A` 调用 `cancel()`（经独立连接执行 `SYSTEM$CANCEL_ALL_QUERIES(<session_id>)`）在约 2.3s 内中止，重复取消与迟到取消均幂等收敛，取消后 `Session A` 执行 `SELECT 42` 仍可用。
  - **未覆盖项（留待后续补齐）**：跨库切换 `USE DATABASE`（需 `CDM_TEST_OWNER` 多库账号验证 `E2`）、Console/Sidecar 完整产品工作台 UI 联动（Step 10）。
  - **清理结果**：临时表 `CDM_STEP3_TMP_*` 已在 `finally` 中 `DROP TABLE IF EXISTS` 清理。
- **Step 4 零 Credit 元数据、对象浏览与 `E2` Key-Pair 实库验证（SF-003 / SF-005 / SF-010 / SF-011，`PARTIAL`）**
  - **版本**：Snowflake 服务端 `10.44.109`；驱动 `net.snowflake:snowflake-jdbc:4.4.2`；`:ds-snowflake:build`、`:ds-snowflake:customFatJar` 通过（`ds-snowflake-lib.jar` 713K，未打入驱动或 Arrow 类）。
  - **已通过断言**：
    - `E2` Key-Pair 实库登录（`CDM_TEST_OWNER` / `CDM_TEST_OWNER_ROLE`，内存解析空口令加密 PKCS#8 PEM 不落盘）与跨库 `USE DATABASE "CDM_TEST_DB_B"` / `USE SCHEMA` 回读一致。
    - 零 Credit 浏览（无 Warehouse 会话）：`listLevels`（含 `SNOWFLAKE_SAMPLE_DATA` 识别为 `IS_IMPORTED_DATABASE=true`）、`detailLevel`、`listLeaf` 全部 6 类对象（`Table`、`View` 排除物化视图不重复、`Materialized`、`Sequence`、`Function`、`Procedure`）。
    - `detailLeaf` / `batchColumns` / `fetchSelectObject`：`SHOW COLUMNS` JSON 完整解析精度/标度/长度/排序规则 `en-ci`/自增 `AUTO_INCREMENT`/虚拟列 `GENERATED`/`TIMESTAMP_TZ(9)`/`VECTOR(FLOAT, 3)`；复合 PK (`PK_S4_PARENT`) 与复合 FK (`FK_S4_CHILD_PARENT`) 严格按 `key_sequence` 排序并保留三段式归属；跨库跨 Schema 同名表（`CDM_TEST_DB_A.SCHEMA_A` / `SCHEMA_B` / `CDM_TEST_DB_B.SCHEMA_A`）与双引号混合大小写表 `"MixedCase_S4"` 完全隔离；重载 Function（`CDM_S4_ADD(NUMBER)` / `CDM_S4_ADD(NUMBER, NUMBER)`）与 Procedure 准确区分参数与函数体。
    - 原生 `GET_DDL` 与回放：`MixedCase_S4`、Secure View、Materialized View、Sequence、重载 Function 与 Procedure 均返回完整 DDL，且在实库重新执行通过。
    - RO 权限隔离（`CDM_TEST_RO` 无 Warehouse）：`CDM_TEST_DB_B` 与 `SCHEMA_B` 不可见且不可越权枚举，已授权的 `CDM_TEST_DB_A.SCHEMA_A` 正常可见。
    - `SfDsBrowseSpi`（已裁剪无用菜单无假按钮）、`SfCmdTemplateSpi`（含重载 `DROP FUNCTION/PROCEDURE` 模板与示例 SQL）、`SfDetermineExceptionSpi`（认证与网络策略分类）契约全部通过。
  - **未覆盖项（留待后续补齐）**：Console/Sidecar 前端对象树与右键菜单端到端 `@Browser` 验证（Step 10）。
  - **清理结果**：测试结束已在 `finally` 清理全部 `CDM_S4_*` 临时对象（跨越 `CDM_TEST_DB_A.SCHEMA_A/B` 与 `CDM_TEST_DB_B.SCHEMA_A`）。
- **Step 5 SQL 语法、拆句、改写、补全与前端格式化验证（SF-012 / SF-013，`PARTIAL`）**
  - **版本**：Snowflake 服务端 `10.44.109`；`:sql-snowflake:build`（ANTLR4 零警告）、`:ds-snowflake:build`、`:ds-snowflake:customFatJar`（`ds-snowflake-lib.jar` 仅内嵌 `dsc-common`、`sql-snowflake`、`sqlc-common`，未打入 `antlr4` 生成器或驱动）；前端 `npm run lint`、`npm run check-i18n`、`npm run test:unit`（5/5 suites, 36/36 tests）、`cd package && ./all_build.sh web` 均退出码 0。
  - **已通过断言**：
    - 拆句与语句分类（`SfSplitAnalysisSpi` / `SnowflakeLexer.g4` / `SnowflakeParser.g4`）：18 条混合脚本（`//`、嵌套 `/* /* */ */`、反斜杠与双写转义单引号字符串、单句 `BEGIN;` / `BEGIN TRANSACTION NAME` 事务 vs Snowflake Scripting `BEGIN...END;` 与 `DECLARE...BEGIN...END;` 块、`$$...$$` 过程体、`COPY INTO` 双向、`CREATE TABLE ... CLONE`、`EXECUTE IMMEDIATE`、`UNDROP TABLE`、`USE DATABASE/SCHEMA/ROLE`）切分与 `SplitQueryType` 全对；未闭合嵌套注释、未闭合 `$$`、未闭合单引号正确抛语法错误。
    - 严格语句语法 `statementRoot`：19 类 Snowflake 特色语法（`db..tbl`、`* EXCLUDE/RENAME`、`col:a.b[0]::VARCHAR`、`LATERAL FLATTEN(INPUT => ...)`、`QUALIFY`、`TABLE(RESULT_SCAN(...))`、`GENERATOR`、`TOP`/`FETCH FIRST`、`CLONE AT(OFFSET => ...)`、`MERGE`、`COPY INTO`、`PUT`/`GET`/`REMOVE`、`EXECUTE IMMEDIATE`、`EXPLAIN USING JSON` 等）全部零语法错误解析通过。
    - 改写（`SfRewriteSpi`）：`LIMIT` / `LIMIT NULL` / `TOP` / `FETCH FIRST/NEXT`（保留更小、截断更大）、CTE + `QUALIFY`、`UNION ALL` 均正确改写；`SHOW` / `DESCRIBE` / `COPY` / `CALL` / `SELECT INTO` / `INSERT` / 多语句保持原样；`rewriteToExplain` 规范化输出 `EXPLAIN USING JSON` 且对不可解释语句返回 `null`。实库执行改写后的 `QUALIFY + LIMIT 5` 返回 5 行，执行 `EXPLAIN USING JSON` 返回含 `GlobalStats` 与 `Operations` 的 JSON 计划。
    - 语言服务与编辑器资源（`SfLanguageSpi` / `SfCompletionStrategyCenter` / `SfEditorResourceSpi`）：有效 SQL 返回空诊断，含中文与 emoji（`🚀`）错误位置正确折算 UTF-16 列号；授权 `FROM` 表与小写未加引号别名列补全生效、`CALL`（裸名/前缀/当前 Schema 限定）保留签名展示并剥离签名插入；未授权表、跨 Schema 对象、`$$...$$` 与 `//` 注释内不泄漏任何补全项；`sf-completion.keywords` 资源正常加载。
    - 前端 `sqlFormat.js`：`sql-formatter@15.8.2` 的 `snowflake` 方言正确格式化 `payload:user.name[0]::VARCHAR`、`* EXCLUDE`、`LATERAL FLATTEN(input => ...)`、`QUALIFY`、`$$...$$`；对 `sql-formatter` 暂不支持的 `db..tbl` 由 `try/catch` 安全降级返回 `null` 不破坏编辑器内容。
  - **未覆盖项（留待后续补齐）**：Monaco 编辑器实机快捷键格式化/撤销、补全下拉与错误波浪线端到端 `@Browser` 验证（Step 10）。
  - **清理结果**：实库仅执行无副作用的 `GENERATOR` 只读查询与 `EXPLAIN USING JSON`，无残留对象。
- **Step 6 内置函数目录、高危管理函数管控、行为分析与安全域验证（SF-014 / SF-015 / SF-016，`PARTIAL`）**
  - **版本**：基于实库 Snowflake `10.44.109` 零 Credit `SHOW BUILTIN FUNCTIONS` 与官方文档（Snowflake 7/8/9/10 Release Notes & SQL Function Reference）；`:sql-snowflake:build`（ANTLR4 零警告）、`:ds-snowflake:build`、`:ds-snowflake:customFatJar` 通过（胖包仅含 `dsc-common`/`sql-snowflake`/`sqlc-common`，且 `sql-snowflake` 已打包两份 JSON 资源）。
  - **已通过断言**：
    - `SF-014`（`SnowflakeVersion` / `SfResourceRegistry` / `SfSysObjectRegistrySpi` / `SfSplitAnalysisSpi`）：解析 `7`/`8`/`9`/`10` 与 `null`/未知版本回退 `LATEST` 准确；版本边界准确区分 `VECTOR_COSINE_SIMILARITY`（8+）、`AI_COMPLETE`/`TO_DECFLOAT`（9+）、`AI_COUNT_TOKENS`（10 专属）与 v7+ 核心函数；普通裸名内置函数 `CALL` 豁免生效；带双引号（`"ABS"`）、限定名（`PUBLIC.ABS`）、自定义 UDF（`MY_CUSTOM_UDF`）、非 `CALL` 动作均不豁免；全部 `SYSTEM$*`（含未来未登记 `SYSTEM$*` 前缀兜底）及 `GET_PRESIGNED_URL`/`BUILD_STAGE_FILE_URL`/`TO_FILE`/`RESULT_SCAN`/`INFER_SCHEMA`/`GET_DDL`/`GENERATE_POSTGRES_ACCESS_TOKEN_FOR_USER` 等特权函数均不豁免；仅 `INFORMATION_SCHEMA` 只读豁免，`ACCOUNT_USAGE` 不豁免；拆句共用 `SfResourceRegistry` 并按版本准确合并 `ADMIN`/`DATA_EXPORT`/`UNSAFE`/`CALL_PROG_OBJ`。
    - `SF-015`（`SfBehaviorAnalysisSpi` + Console 真实 `BehaviorRelations.flattenResource()`）：普通查询仅需目标表 `READ` 且普通内置函数免鉴权；别名、子查询、递归 CTE、`db..tbl` 跨库省略 Schema、3 段式跨库、`CREATE TABLE ... CLONE` 源表 `READ`、`COPY INTO` 双向（含 `@stage` 与 `'s3://...'`）、`PUT`/`GET`/`REMOVE`、`SELECT $1 FROM @stage ... WHERE`、`MERGE`、`UPDATE` 别名（含拒绝派生表别名）、`INSERT OVERWRITE`（`INSERT + DELETE`）、`ALTER TABLE ... SWAP WITH` 双表 `ALTER`、`CALL`、`SYSTEM$CANCEL_QUERY`、引号/限定名函数、`RESULT_SCAN`、静态与动态 `IDENTIFIER(...)`、`EXECUTE IMMEDIATE`、`BEGIN ... END` 匿名块（强制 `UNSAFE` 且透出内部 `INSERT`）以及 `EXPLAIN` 降级 `READ` 均全部通过；Step 5 `SfStep5Probe` 回归零回退。
    - `SF-016`（`SfSecRulesSupportSpi` / `SfSecDomainResolveSpi`）：支持 `Catalog`/`Schema`/`Table`/`View`/`Materialized`（敏感数据含 `Column`）范围配置；`SELECT *`、无 `WHERE` 的 `UPDATE`/`DELETE`、未指定列 `INSERT`、无主键 `CREATE TABLE` 均产出准确安全域与三段式资源定位；不可解析语句在行为分析与安全域两条链路均抛 `ThirdPartyApiException` 阻断，不自动放行。
  - **未覆盖项（留待后续补齐）**：Console 真实权限中心/SQL 审核规则引擎端到端配置与工单/工作台阻断验证（Step 10）。
  - **清理结果**：实库仅执行只读 `SHOW BUILTIN FUNCTIONS` 采集目录，无写入或残留对象。
- **Step 7 列血缘与原生 `EXPLAIN USING JSON` 执行计划验证（SF-017 / SF-018，`PARTIAL`）**
  - **版本**：Snowflake 服务端 `10.44.109`；`:sql-snowflake:build`（修复 `SnowflakeParser.g4` 裸 `JOIN` 语法后 ANTLR4 零警告）、`:ds-snowflake:build`、`:ds-snowflake:customFatJar` 通过（零警告，胖包仅内嵌 `dsc-common`/`sql-snowflake`/`sqlc-common`）。
  - **已通过断言**：
    - `SF-017`（`SfLineageAnalysisSpi` / `SfLineageVisitor` / `SfStarEntry`）：裸列、别名、3 段式与 `db..tbl` 省略 Schema、`JOIN`/`USING`、CTE、`WITH RECURSIVE` CTE、`UNION ALL`、视图边界（保留 `V_USERS.PHONE`）、`SELECT *`、`u.*`、`* EXCLUDE / RENAME / REPLACE`（含嵌套 CTE 与 JOIN 限定星号）、半结构化路径与强转（`payload:user.phone[0]::VARCHAR`、`e.payload:items[e.idx].secret::VARCHAR`）、`LATERAL FLATTEN(INPUT => ...)` / `TABLE(FLATTEN(...))`（6 固定输出列全部继承 `INPUT` 溯源）、纯合成 `TABLE(GENERATOR(...))` 全部精确溯源；`RESULT_SCAN`、`@stage`、动态 `IDENTIFIER($var)`、自定义 UDF、限定名/引号名/`SYSTEM$*` 函数、绑定变量、无别名派生表达式及非 `SELECT` 语句全部 fail-closed 抛 `ThirdPartyApiException`（不解除脱敏）。
    - `SF-018`（`SfExplainPlanSpi` + `SfRewriteSpi` + 实库 `SfSession`）：
      - 实库通过真实 `SfSessionFactory`/`SfSession` 执行改写后的 `EXPLAIN USING JSON` 覆盖 `SELECT JOIN + GROUP BY`、`UPDATE`、`DELETE`、`MERGE`，均返回 `ExplainPlanSource.NATIVE`、`GlobalStats`（`partitionsTotal`/`partitionsAssigned`/`bytesAssigned`）与完整算子树，且 `estimatedRows` 诚实保持 `null`（不伪造行估算）、不发出 `MetadataChanged`、**`UPDATE`/`DELETE`/`MERGE` 解释执行后原表行数与数值完全未变更**；双并发 `EXPLAIN` 会话互不串扰。
      - `STATEMENT` 降级与边界：`INSERT ... VALUES` 2 行降级 `STATEMENT` 返回 `estimatedRows=2.0`；无原生结果的 `UPDATE` 降级 `STATEMENT` 保持 `estimatedRows=null`；报错且无 DML 关系返回 `source=null` 空计划；多步 `Operations` JSON 自动加步前缀（`0-0`/`1-0`）避免节点 ID 冲突；`supportByQueryType` 准确覆盖 `SELECT`/`INSERT`/`UPDATE`/`DELETE`/`MERGE`。
    - Step 5（`SfStep5Probe`）与 Step 6（`SfStep6Probe`）全量回归通过（零回退）。
  - **未覆盖项（留待后续补齐）**：Console 敏感脱敏实机联动与工单/CI-CD 提交-审核-执行计划-执行闭环（`SF-019` / Step 10 `@Browser` 端到端验证）。
  - **清理结果**：实库仅使用 `TEMP TABLE CDM_S7_A/B`，会话关闭后自动销毁，无残留对象。
- **Step 8 数据编辑（原子唯一性守卫 CRUD）与全类型 SQL 导出回放验证（SF-020 / SF-021，`PARTIAL`）**
  - **版本**：Snowflake 服务端 `10.44.109`；驱动 `net.snowflake:snowflake-jdbc:4.4.2`；`:cg-schema:build`、`:cgdm-plugin-sdk:build`、`:cgdm-console:compileJava`、`:cgdm-console:test`、`:ds-snowflake:build`、`:ds-snowflake:customFatJar`、`:plus-file-convert:build` 均通过（零平台 SDK / 前端入侵）。
  - **已通过断言**：
    - `SF-020`（`SfDataEditorSpi`、`SfDataEditorUtils`、`DsDataEditorServiceImpl` 插件错误国际化转换）：
      - `requiresServerMetadata() = true`，防止前端伪造列头绕过；按表类型与列可比性分层：Hybrid 表（强制主键）走原生主键 `WHERE` 与单行重载；Standard/Transient/Temporary 表开放完整 `INSERT` / `UPDATE` / `DELETE`，`UPDATE`/`DELETE` 自动附加单语句同快照唯一性守卫 `AND (SELECT COUNT(*) FROM T WHERE ...) = 1`（声明 PK/UK 优先按键定位，无键表按全部精确可比非虚拟标量列定位，排除 `FLOAT`/半结构化/空间/向量列）；View/Materialized View/External/Dynamic/Iceberg/Event/Imported DB 表及仅含不可精确比较列的表自动只读。
      - 实库 `CDM_TEST_OWNER`（Key-Pair）验证：
        1. **声明 PK 的 Standard 表**：`INSERT`（含 `VARIANT`/`GEOGRAPHY` 自动走 `INSERT ... SELECT`）→ 守卫 `UPDATE`（同时修改 `VARCHAR` + `VARIANT` `PARSE_JSON` + `GEOGRAPHY` `TO_GEOGRAPHY`）并触发 `afterExecute` 单行重载校验虚拟列 `GEN_COL` 更新 → 守卫 `DELETE` 全部返回影响 1 行；写入两条相同主键 `ID=100` 的重复行后执行守卫 `UPDATE` 与 `DELETE`，均返回影响 **0 行**、`validateUpdateCount(0)` 抛 `SF_DATA_EDITOR_ROW_NOT_UNIQUE_OR_MISSING`，两条重复行完全未受破坏。
        2. **无主键 17 列全类型 Standard 表**（含 `AUTOINCREMENT`、38 位 `NUMBER(38,0)`、`BINARY(16)`、`TIME(9)`、`TIMESTAMP_NTZ/LTZ/TZ(9)`、含 `'`/`\`/`\n`/中文/`🚀` 字符串、`VARIANT`/`OBJECT`/`ARRAY`/`GEOGRAPHY`/`GEOMETRY`、`NULL` 与虚拟列）：直接使用 `ResultFileReader` 展示字符串构造守卫 `UPDATE`（17 列）与含 `NULL` 列的守卫 `DELETE` 均精准影响 1 行；插入两条完全相同行后执行守卫 `UPDATE`/`DELETE` 均影响 **0 行**且原数据未受破坏；实库 View 判定只读；`VALUES (DEFAULT)` 全默认插入通过。
        3. Hybrid 表直走主键（无多余 `COUNT(*)` 子查询）及各类只读表/无标量列表/非法分页/影响行数校验全部通过元数据夹具断言。
    - `SF-021`（`SnowflakeValueHandler` / `SqlFileFormatConvert` / `SqlRowData` / `SfSqlValues`）：
      - 实库通过真实 `SfColReader` → `FileResultSetOutputStream` → `ResultFileReader` → `SqlFileFormatConvert` 导出 17 列 × 3 行（单行 `INSERT ... SELECT`、合并批写 `INSERT ... SELECT ... UNION ALL SELECT ...` 及脱敏后 `NUMBER` 转字符串降级），导出 `.sql` 文件直接回放至实库隔离目标表逐行逐列比对 100% 等价。
  - **未覆盖项（留待后续补齐）**：Console/Sidecar 实机表数据视图 UI 与结果导出下载端到端 `@Browser` 验证（Step 10）；Hybrid Table 实库写入受限于试用版账号区域特性。
  - **清理结果**：测试结束已在 `finally` 中 `DROP VIEW/TABLE IF EXISTS` 清理全部 `STEP8A_*` 临时对象，临时导出目录已递归删除。
- **Step 9 前端 Snowflake 图标、连接表单细节与全量国际化收口（SF-003 / SF-022，`PARTIAL`）**
  - **版本**：Snowflake 服务端 `10.44.109`；`:ds-snowflake:build`、`:ds-snowflake:customFatJar` 通过；前端 `npm run lint`、`npm run check-i18n`、`npm run test:unit`（5/5 suites, 36/36 tests）、`cd package && ./all_build.sh web` 均退出码 0。
  - **已通过断言**：
    - 图标资源与注册：新增 `frontend/src/assets/datasource/snowflake.svg`（复用既有 `icon-svg-Snowflake` 矢量路径），已注册至 `CustomIcon.vue`（联动 `DataSourceIcon` / 选型弹窗 / 头部 / 对象树）与 `CCDataSourceIcon.vue`。
    - Key-Pair 浏览器单行 PEM 粘贴修复（`SfDsFactory.encodePemToBase64`）：改用 `Pattern.DOTALL` 区块正则匹配并校验 `BEGIN/END` 标签一致，覆盖多行 PEM、`<input type="password">` 剥离换行后的单行 PEM、空格拼接 PEM、Base64 编码单行 PEM 与裸 DER，并实库通过单行 PEM 登录 `CDM_TEST_OWNER`（`10.44.109`）验证；头尾不匹配、尾随垃圾、空体、双块与非法 Base64 均明确抛 `CONFIG_SF_PRIVATE_KEY_ERROR`。
    - 连接表单排版与说明收口：`SfConfigSpi.customizePanels` 为 `host` 增加 `账户地址` / `Account Host` 与 HTTPS 443 说明并保留 `NetworkAddress`（含端口 `443` 与 SSH 兼容），为 `GENERAL`/`ADVANCED` 长说明字段统一开启 `descriptionAsPopover` 气泡；`UiFormField.vue` 扩展 `NetworkAddress` 气泡说明并将 `.ui-form-field-with-help` 首项宽度对齐 `--datasource-form-control-width`（`380px`），`OptionsField.vue` / `NetworkAddressField.vue` / `DataSourceInfo.vue` 统一 `380px` 与窄屏 `max-width: 100%` 自适应；清除 `sf-config*.properties` 中会被 `v-html` 吞掉的 `<account>` 尖括号占位符。
    - 全量国际化巡检：`sf-config`（41/41/41）、`sf-ds`（17/17/17）、`sql-snowflake`（3/3/3）、平台 `label*.properties` 与前端 `locales/{zh,en}.json` 键值 100% 对齐，无空值、无未转义 HTML 标签，新增前端改动零硬编码中文。
  - **未覆盖项（留待后续补齐）**：桌面端/窄屏/暗色模式实机页面视觉与交互 `@Browser` 复测（Step 10）。
  - **清理结果**：实库仅执行只读 `SELECT CURRENT_USER(), CURRENT_ROLE(), CURRENT_VERSION()`，无写入残留。
