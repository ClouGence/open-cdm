# 数据源专项测试

`tests/datasource/` 统一管理单个数据源的测试矩阵和复测说明。

目录约定：

```text
tests/datasource/<datasource>/
├── README.md                 # 环境要求和复跑入口
├── *-test-matrix.md          # 能力矩阵、执行证据和未覆盖门禁
└── optional helper scripts   # 驱动准备等不绕过产品链路的辅助脚本
```

本目录不存放 Docker Compose 数据库环境、厂商二进制、数据库数据、License、真实凭据或生成日志：

- Docker Compose 测试数据库放在 `tests/dbs/`；
- Gradle/Java 公共数据源测试放在 `tests/ds-test/`；
- @Browser 数据源用户流程放在 `tests/frontend/datasource/`；
- 各数据源专项矩阵和辅助脚本放在本目录；产品验收必须从 CloudDM 页面或运行时链路执行。

当前已纳入：

- [`goldendb/`](goldendb/README.md)：GoldenDB MySQL/Oracle 兼容模式专项测试。
- [`hana/`](hana/README.md)：HANA 2.0 Platform 固定验证基线、环境准备和能力矩阵；实际环境待部署。
- [`iotdb/`](iotdb/README.md)：IoTDB 1.3.x 树模型与 2.x 双模型的接入基线、实库样本和能力矩阵。
- [`opensearch/`](opensearch/README.md)：OpenSearch 2.x/3.x 版本矩阵、传输原型、3.9.0 直接连接/分页验证，以及独立插件注册和驱动准备；产品会话/查询待接入。
- [`snowflake/`](snowflake/README.md)：Snowflake 云原生数据平台接入基线、PAT/Key-Pair 认证、Cloud Services 零 Credit 元数据、SQL 治理与保守数据编辑能力矩阵。
