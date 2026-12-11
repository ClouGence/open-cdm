## 新增

- 新增查询和变更工单可选的 AI SQL 分析，结合查询与变更语句的执行计划、表结构和安全规则结果生成诊断（[PR #507](https://github.com/ClouGence/open-cdm/pull/507)）。
- 新增 CloudDM OpenAPI V1 插件支持，可通过子账号 AK/SK 签名访问数据源管理、库表元数据、数据操作和子账号管理接口（[PR #492](https://github.com/ClouGence/open-cdm/pull/492)）。
- 新增通过审计导出插件实时向 Kafka 投递 SQL 审计事件的能力，支持失败重试，SQL 审计页面同时展示查询返回行数（[PR #500](https://github.com/ClouGence/open-cdm/pull/500)）。
- 新增 Console + Sidecar 分离部署下的 Console 多活支持，机器列表可查看控制集群和工作集群。新装或升级时，每个 Console 实例需要配置稳定且唯一的 `clouddm.console.cluster.instance-id`（[PR #485](https://github.com/ClouGence/open-cdm/pull/485)）。
- 新增 Console 商业插件管理，支持上传插件、管理版本，并在控制集群节点间同步（[PR #485](https://github.com/ClouGence/open-cdm/pull/485)）。
- 新增 SQL 审计日志的环境列和环境筛选，新日志记录 SQL 执行时所属的环境（[PR #494](https://github.com/ClouGence/open-cdm/pull/494)）。
- 新增 SQL 工作台数据编辑器，可在支持编辑的数据源中新增、修改或删除表和集合中的记录，支持筛选、排序、搜索和查询结果导出（[PR #491](https://github.com/ClouGence/open-cdm/pull/491)）。
- 新增 DB2 SQL 补全、语法校验和拆句支持，以及达梦 SQL 语法校验（[PR #491](https://github.com/ClouGence/open-cdm/pull/491)）。
- 新增工单自动执行任务列表的逐语句影响行数展示，由社区贡献者 [@congshenV](https://github.com/congshenV) 提交，感谢贡献（[PR #481](https://github.com/ClouGence/open-cdm/pull/481)）。
- 新增子账号资源移交，管理员可将个人 SQL 脚本、发布流和未结束工单移交给同一主账号下的其他子账号。系统会阻止删除仍持有这些资源的子账号（[PR #499](https://github.com/ClouGence/open-cdm/pull/499)）。
- 新增自定义角色的资源范围配置，管理员可限定子账号申请权限时可见的环境、数据源、库和表（[PR #506](https://github.com/ClouGence/open-cdm/pull/506)）。
- 新增 Redis/Valkey 数据源的无密码连接选项（[PR #480](https://github.com/ClouGence/open-cdm/pull/480)）（[PR #514](https://github.com/ClouGence/open-cdm/pull/514)）。
- 新增离线 JDBC 驱动包构建流程，可生成用于离线部署的 `drivers.tar.gz`（[PR #496](https://github.com/ClouGence/open-cdm/pull/496)）。

## 修复

- 修复 MySQL SQL 分析无法识别 `ALTER TABLE` 中的 `ALGORITHM` 和 `LOCK` 子句的问题，由社区贡献者 [@congshenV](https://github.com/congshenV) 提交，感谢贡献（[PR #512](https://github.com/ClouGence/open-cdm/pull/512)）。
- 修复 Excel 导出仅选择部分结果列时失败，以及重复列名导致导出内容和批注错位的问题（[PR #483](https://github.com/ClouGence/open-cdm/pull/483)）。
- 修复 Oracle 和 OceanBase Oracle 模式下的数据编辑分页和行标识问题，以及 AnalyticDB MySQL、达梦和 DB2 的元数据查找问题（[PR #491](https://github.com/ClouGence/open-cdm/pull/491)）。
- 修复 OpenAPI 数据操作可能在 SQL 会话释放完成前返回的问题（[PR #491](https://github.com/ClouGence/open-cdm/pull/491)）。
- 修复工单预分析任务受应用与数据库时区差异影响的租约判断，以及对不支持事务的数据源执行计划分析时尝试回滚的问题（[PR #507](https://github.com/ClouGence/open-cdm/pull/507)）。
- 修复工单分析和系统执行步骤的处理人显示，手工执行步骤仍显示实际操作人（[PR #499](https://github.com/ClouGence/open-cdm/pull/499)）。
- 修复内置审批流程配置页的下拉选项被容器裁切的问题，由社区贡献者 [@key9527](https://github.com/key9527) 提交，感谢贡献（[PR #488](https://github.com/ClouGence/open-cdm/pull/488)）。
- 修复 SQL Server JDBC 12.10.2 的 Maven 依赖坐标，恢复在线下载和离线打包（[PR #496](https://github.com/ClouGence/open-cdm/pull/496)）。修复多个驱动版本并存时，同名 JDBC 适配器可能互相覆盖的问题（[PR #514](https://github.com/ClouGence/open-cdm/pull/514)）。
- 修复 Redis 在服务端未提供 `CONFIG` 命令时无法列出逻辑库的问题，以及 Valkey 探测后未恢复原逻辑库的问题（[PR #514](https://github.com/ClouGence/open-cdm/pull/514)）。
