# Snowflake 数据源专项测试

用于管理 Snowflake 数据源的验证基线、环境准备、能力矩阵与复测入口。实际能力与验收证据记录在 [snowflake-test-matrix.md](snowflake-test-matrix.md)；长期页面复测流程后续维护在 `tests/frontend/datasource/snowflake_datasource.md`。

> 本目录不提交真实账号、PAT Token、RSA 私钥、厂商二进制、运行数据或生成日志。

## 1. 固定验证基线

| 维度 | 基线约定 |
| --- | --- |
| 产品与版本 | Snowflake 云原生数据平台（持续滚动发布，服务端版本以 `SELECT CURRENT_VERSION()` 回读为准） |
| 部署类型 | 云数据库（`displayGroup = 3`）；仅归属 `INDEPENDENT_CLOUD_PLATFORM`（独立云平台） |
| 驱动家族 | `Snowflake JDBC`（`net.snowflake:snowflake-jdbc`，3.24+ / 4.x 支持 PAT 与 `private_key_base64`） |
| 认证模式 | PAT（Programmatic Access Token）、Key-Pair（RSA 2048+ PKCS#8，内存传参不落盘）、账号密码 |
| 会话与事务 | 支持连接内 `USE DATABASE` / `USE SCHEMA`；仅支持 `READ COMMITTED`；DDL 隐式提交；不支持连接级 `readOnly`；建连默认 `ABORT_DETACHED_QUERY=TRUE` |
| 首期对象范围 | `Catalog (Database)` → `Schema` → `Table`、`View`、`Materialized View`、`Sequence`、`Function`、`Procedure`（全 `SHOW` 零 Credit 采集 + `GET_DDL`） |
| 首期数据编辑边界 | 保守策略：Standard / Transient / Temporary 表仅开放 `INSERT`（禁 `UPDATE`/`DELETE`）；Hybrid 表开放完整行级编辑；视图/外部表/动态表/共享库表只读 |
| JDK 17+ 兼容 | 发行包 [setenv.sh](../../../package/pkg/bin/setenv.sh) 配置 `--add-opens=java.base/java.nio=ALL-UNNAMED`，驱动侧保留 `AUTO/ARROW/JSON` 兼容兜底 |

## 2. 环境组合与样本约定

| 组合编号 | 认证方式 | 账号范围 | 覆盖目标 |
| --- | --- | --- | --- |
| `E1` | PAT（单库账号） | 单库读写/建表权限 + 指定 Warehouse | 连接、会话、元数据、`GET_DDL`、手写 DDL 刷新、SQL 引擎/治理/脱敏、`EXPLAIN USING JSON`、Standard 表 `INSERT` 与导出 |
| `E2` | RSA Key-Pair（多库管理账号） | 两个隔离库 `CDM_TEST_DB_A/B` + Owner / RW / RO 三级角色 | Key-Pair 认证、跨库切换 `USE DATABASE`、跨库同名对象隔离、数据库原生只读/受限可见性 |

### 样本对象（F1–F6）

- **F1（基础表与约束）**：标准表（单列/复合 PK、非空 UK、FK、自增 `IDENTITY`、默认值、列/表注释）、Transient 表、若环境支持则含 Hybrid 表。
- **F2（跨库/跨 Schema 同名与引号标识符）**：同库不同 Schema（`SCHEMA_A`/`SCHEMA_B`）及跨库（`CDM_TEST_DB_A`/`CDM_TEST_DB_B`）同名表，以及带双引号混合大小写表名/列名（如 `"MixedCase_Tbl"`）。
- **F3（全数据类型与精度）**：`NUMBER(38,0)`、`NUMBER(18,6)`、`FLOAT`、`DECFLOAT`、`BOOLEAN`、`VARCHAR`（Unicode/反斜杠/单引号）、`BINARY`、`DATE`、`TIME(9)`、`TIMESTAMP_NTZ(9)`、`TIMESTAMP_LTZ(9)`、`TIMESTAMP_TZ(9)`、`VARIANT`、`OBJECT`、`ARRAY`、`GEOGRAPHY`、`GEOMETRY`、`VECTOR(FLOAT, 3)`、`NULL`。
- **F4（多对象与重载程序）**：普通视图、Secure View、物化视图、Sequence、同名不同参数签名的重载 UDF（Scalar/Tabular）与 Stored Procedure（Snowflake Scripting `$$...$$`）。
- **F5（复杂 SQL 与高危治理样本）**：CTE、`QUALIFY`、`SELECT * EXCLUDE/RENAME`、`LATERAL FLATTEN`、`col:a.b[0]::VARCHAR`、`db..tbl`、`MERGE`、`CREATE TABLE ... CLONE ...`、`COPY INTO` 双向、`PUT/GET/REMOVE`、`EXECUTE IMMEDIATE`、`RESULT_SCAN`、`SYSTEM$*` 管理函数、含 `//` 与嵌套 `/* */` 注释脚本。
- **F6（并发与长查询）**：双会话并发取消（`CALL SYSTEM$WAIT(30)`）、慢查询超时、断网与流式结果中止。

## 3. 常用验证命令

```bash
# 公共模块与插件编译
cd backend && ./gradlew :cg-schema:build :cg-drivers:build :cgdm-plugin-sdk:build
cd backend && ./gradlew :sql-snowflake:build :ds-snowflake:build :ds-snowflake:customFatJar

# 公共回归与格式化
./scripts/format_java.sh
cd backend && ./gradlew :s-test:test

# 前端构建与校验
cd frontend && npm run lint && npm run check-i18n
cd package && ./all_build.sh web

# 离线驱动包与发行包验证
./package/build-offline-drivers.sh
cd package && ./package.sh --build
```
