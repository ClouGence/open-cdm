# CloudDM Web 验证地图

在[技能说明](../SKILL.md)的启动命令中以功能 ID 替换 `all`，或使用分组名。点击条目查看前提、操作、断言和扩展复测要点。

路由列包括兼容入口。登记表示有对应验证步骤，执行结果以当次 `results.json` 为准。缺少前提时按入口记录 BLOCKED，不能用其他入口替代。

## 安装与个人资料 (core)

| ID | 功能 | 关联路由 |
| --- | --- | --- |
| install | [新装 CloudDM Alone](install.md) | `/initialization` |
| theme | [登录页外观](theme.md) | `/login` |
| profile | [修改个人资料中的用户名](profile.md) | `/settings/profile` |
| security | [查看个人安全设置](security.md) | `/settings/profile` |

## 工作台与登录 (common)

| ID | 功能 | 关联路由 |
| --- | --- | --- |
| first-login | [新建子账号首次登录](common/first-login.md) | `/login`、`/manager/account` |
| language | [登录语言](common/language.md) | `/login` |
| login-feedback | [登录必填提示](common/login-feedback.md) | `/login` |
| home-navigation | [首页与路由回退](common/home-navigation.md) | `/`、`/system`、`/:pathMatch(.*)*`、`/sql`、`/system/preference`、`/system/account`、`/system/management/accounts`、`/system/management/accounts/account`、`/system/role`、`/system/management/accounts/role`、`/manager/account/role`、`/system/management/logs`、`/system/management/logs/operation`、`/system/management/logs/sql`、`/system/sql_log`、`/system/env`、`/dmrulelist`、`/system/dmrulelist`、`/dmspeclist`、`/system/dmspeclist`、`/dmrule/create`、`/system/dmrule/create`、`/dmmachine`、`/system/dmmachine`、`/data-access/cluster` |
| workbench | [工作台布局与返回](common/workbench.md) | `/settings/profile`、`/sql` |
| offline-assets | [离线运行时资源](common/offline-assets.md) | `/settings/profile`、`/sql` |
| profile-fields | [个人联系方式与密码编辑](common/profile-fields.md) | `/userCenter`、`/system/profile`、`/settings/profile` |
| confirm-draft | [未保存配置的确认弹窗](common/confirm-draft.md) | `/settings/preferences` |
| field-help | [字段说明浮层](common/field-help.md) | `/datasource/add` |
| row-actions | [实例行内操作](common/row-actions.md) | `/datasource` |

## 数据源与 SQL (query)

| ID | 功能 | 关联路由 |
| --- | --- | --- |
| instance-catalog | [实例列表与类型筛选](query/instance-catalog.md) | `/datasource`、`/dmdatasource`、`/datasource/add` |
| instance-test | [按实例测试连接](query/instance-test.md) | `/datasource` |
| query-environment | [环境管理与策略绑定](query/query-environment.md) | `/env`、`/system/env` |
| sql-workspace | [工作台布局、加载与刷新](query/sql-workspace.md) | `/sql` |
| sql-start | [空工作台引导](query/sql-start.md) | `/sql` |
| sql-connection | [工作台连接与会话恢复](query/sql-connection.md) | `/sql` |
| sql-execute | [执行 SQL 与核对消息](query/sql-execute.md) | `/sql` |
| sql-editor | [编辑、格式化与语句选择](query/sql-editor.md) | `/sql` |
| sql-plan | [查询执行计划](query/sql-plan.md) | `/sql` |
| sql-results | [查询结果浏览与转置](query/sql-results.md) | `/sql` |
| sql-export | [导出查询结果与下载](query/sql-export.md) | `/sql` |
| sql-favorites | [SQL 收藏](query/sql-favorites.md) | `/sql` |
| sql-objects | [对象树与元数据](query/sql-objects.md) | `/sql` |
| sql-design | [表结构设计与 SQL 预览](query/sql-design.md) | `/sql` |
| sql-data | [表数据编辑器](query/sql-data.md) | `/sql` |
| sql-assistant | [AI SQL 助手](query/sql-assistant.md) | `/sql` |
| sql-transaction | [事务与隔离级别](query/sql-transaction.md) | `/sql` |
| sql-ticket-preview | [从查询提交工单](query/sql-ticket-preview.md) | `/sql` |
| sql-tabs | [多查询窗口](query/sql-tabs.md) | `/sql` |
| ds-mysql | [自建 MySQL 实例配置](query/ds-mysql.md) | `/datasource`、`/datasource/add` |
| ds-oracle | [Oracle 实例配置](query/ds-oracle.md) | `/datasource`、`/datasource/add` |
| ds-sqlserver | [SQL Server 实例配置](query/ds-sqlserver.md) | `/datasource`、`/datasource/add` |
| ds-postgresql | [PostgreSQL 实例配置](query/ds-postgresql.md) | `/datasource`、`/datasource/add` |
| ds-cockroachdb | [CockroachDB 实例配置](query/ds-cockroachdb.md) | `/datasource`、`/datasource/add` |
| ds-halo | [Halo 实例配置](query/ds-halo.md) | `/datasource`、`/datasource/add` |
| ds-mariadb | [MariaDB 实例配置](query/ds-mariadb.md) | `/datasource`、`/datasource/add` |
| ds-tidb | [TiDB 实例配置](query/ds-tidb.md) | `/datasource`、`/datasource/add` |
| ds-dameng | [达梦 实例配置](query/ds-dameng.md) | `/datasource`、`/datasource/add` |
| ds-kingbaseespostgresql | [KingbaseES PostgreSQL 实例配置](query/ds-kingbaseespostgresql.md) | `/datasource`、`/datasource/add` |
| ds-kingbaseesmysql | [KingbaseES MySQL 实例配置](query/ds-kingbaseesmysql.md) | `/datasource`、`/datasource/add` |
| ds-kingbaseesoracle | [KingbaseES Oracle 实例配置](query/ds-kingbaseesoracle.md) | `/datasource`、`/datasource/add` |
| ds-kingbaseessqlserver | [KingbaseES SQLServer 实例配置](query/ds-kingbaseessqlserver.md) | `/datasource`、`/datasource/add` |
| ds-goldendbmysql | [GoldenDB MySQL 实例配置](query/ds-goldendbmysql.md) | `/datasource`、`/datasource/add` |
| ds-goldendboracle | [GoldenDB Oracle 实例配置](query/ds-goldendboracle.md) | `/datasource`、`/datasource/add` |
| ds-yashandboracle | [YashanDB Oracle 实例配置](query/ds-yashandboracle.md) | `/datasource`、`/datasource/add` |
| ds-yashandbmysql | [YashanDB MySQL 实例配置](query/ds-yashandbmysql.md) | `/datasource`、`/datasource/add` |
| ds-oceanbase | [OceanBase MySQL 实例配置](query/ds-oceanbase.md) | `/datasource`、`/datasource/add` |
| ds-obfororacle | [OceanBase Oracle 实例配置](query/ds-obfororacle.md) | `/datasource`、`/datasource/add` |
| ds-db2 | [DB2 z/OS 实例配置](query/ds-db2.md) | `/datasource`、`/datasource/add` |
| ds-db2fori | [DB2 IBM i 实例配置](query/ds-db2fori.md) | `/datasource`、`/datasource/add` |
| ds-hana | [SAP HANA 实例配置](query/ds-hana.md) | `/datasource`、`/datasource/add` |
| ds-gaussdbforopengauss | [openGauss 实例配置](query/ds-gaussdbforopengauss.md) | `/datasource`、`/datasource/add` |
| ds-gaussdb | [GaussDB 实例配置](query/ds-gaussdb.md) | `/datasource`、`/datasource/add` |
| ds-polardbmysql | [PolarDB MySQL 实例配置](query/ds-polardbmysql.md) | `/datasource`、`/datasource/add` |
| ds-polardbx | [PolarDB-X 实例配置](query/ds-polardbx.md) | `/datasource`、`/datasource/add` |
| ds-polardbpg | [PolarDB PostgreSQL 实例配置](query/ds-polardbpg.md) | `/datasource`、`/datasource/add` |
| ds-starrocks | [StarRocks 实例配置](query/ds-starrocks.md) | `/datasource`、`/datasource/add` |
| ds-doris | [Doris 实例配置](query/ds-doris.md) | `/datasource`、`/datasource/add` |
| ds-selectdb | [SelectDB 实例配置](query/ds-selectdb.md) | `/datasource`、`/datasource/add` |
| ds-clickhouse | [ClickHouse 实例配置](query/ds-clickhouse.md) | `/datasource`、`/datasource/add` |
| ds-greenplum | [Greenplum 实例配置](query/ds-greenplum.md) | `/datasource`、`/datasource/add` |
| ds-cloudberry | [Cloudberry 实例配置](query/ds-cloudberry.md) | `/datasource`、`/datasource/add` |
| ds-iotdb | [Apache IoTDB 实例配置](query/ds-iotdb.md) | `/datasource`、`/datasource/add` |
| ds-greptimedb | [GreptimeDB 实例配置](query/ds-greptimedb.md) | `/datasource`、`/datasource/add` |
| ds-redis | [Redis 实例配置](query/ds-redis.md) | `/datasource`、`/datasource/add` |
| ds-valkey | [Valkey 实例配置](query/ds-valkey.md) | `/datasource`、`/datasource/add` |
| ds-mongodb | [MongoDB 实例配置](query/ds-mongodb.md) | `/datasource`、`/datasource/add` |
| ds-kafka | [Kafka 实例配置](query/ds-kafka.md) | `/datasource`、`/datasource/add` |
| ds-elasticsearch | [Elasticsearch 实例配置](query/ds-elasticsearch.md) | `/datasource`、`/datasource/add` |
| ds-opensearch | [OpenSearch 实例配置](query/ds-opensearch.md) | `/datasource`、`/datasource/add` |
| ds-etcd | [Etcd 实例配置](query/ds-etcd.md) | `/datasource`、`/datasource/add` |
| ds-adbformysql | [AnalyticDB MySQL 实例配置](query/ds-adbformysql.md) | `/datasource`、`/datasource/add` |
| ds-redshift | [Redshift 实例配置](query/ds-redshift.md) | `/datasource`、`/datasource/add` |
| ds-hologres | [Hologres 实例配置](query/ds-hologres.md) | `/datasource`、`/datasource/add` |
| ds-maxcompute | [MaxCompute 实例配置](query/ds-maxcompute.md) | `/datasource`、`/datasource/add` |

## 工单、CI/CD 和集成 (workflow)

| ID | 功能 | 关联路由 |
| --- | --- | --- |
| ticket-list | [检索工单与切换处理范围](workflow/ticket-list.md) | `/ticket` |
| ticket-import | [从文件导入数据](workflow/ticket-import.md) | `/ticket_create`、`/ticket/:id` |
| ticket-create | [创建 SQL 工单与校验](workflow/ticket-create.md) | `/ticket_create` |
| ticket-upload | [工单编辑与导入文件入口](workflow/ticket-upload.md) | `/ticket_create` |
| ticket-detail | [工单详情、审批与执行](workflow/ticket-detail.md) | `/ticket/:id` |
| ticket-similar | [创建相似工单](workflow/ticket-similar.md) | `/ticket/:id`、`/ticket_create` |
| rollback-backups | [备份管理与数据回滚](workflow/rollback-backups.md) | `/data-access/backups` |
| cicd-list | [发布流列表与管理](workflow/cicd-list.md) | `/cicd` |
| cicd-create | [新建单一发布流](workflow/cicd-create.md) | `/cicd/create` |
| cicd-batch | [发布流编排](workflow/cicd-batch.md) | `/cicd/create` |
| cicd-detail | [发布配置、变更记录和级联进度](workflow/cicd-detail.md) | `/cicd/:id`、`/cicd/:id/config`、`/cicd/:id/release-flow/add`、`/cicd/:id/change-records`、`/cicd/change/:id` |
| integration-git | [Git Ops 配置](workflow/integration-git.md) | `/system/devops`、`/integrations/git`、`/integrations/git/create`、`/integrations/git/:scmId/edit` |
| integration-im | [IM 通知配置](workflow/integration-im.md) | `/system/im`、`/integrations/im`、`/integrations/im/create`、`/integrations/im/:imId/edit` |
| integration-sso | [单点登录提供者](workflow/integration-sso.md) | `/system/sso`、`/integrations/sso`、`/integrations/sso/create`、`/integrations/sso/:type/edit` |
| approval-teams | [审批团队管理](workflow/approval-teams.md) | `/integrations/approval` |
| approval-engine | [内置审批引擎与流程编排](workflow/approval-engine.md) | `/integrations/approval`、`/integrations/approval/create`、`/integrations/approval/internal/:engineId/edit` |
| approval-provider | [第三方审批配置](workflow/approval-provider.md) | `/integrations/approval`、`/integrations/approval/create`、`/integrations/approval/:type/edit` |

## 系统与权限 (management)

| ID | 功能 | 关联路由 |
| --- | --- | --- |
| accounts | [子账号管理](management/accounts.md) | `/manager/account`、`/system/account`、`/system/management/accounts`、`/system/management/accounts/account` |
| resource-transfer | [子账号资源移交](management/resource-transfer.md) | `/manager/account` |
| account-grants | [单账号资源授权](management/account-grants.md) | `/system/account/authdm/:uid`、`/system/authdm` |
| batch-grants | [批量授权与移除](management/batch-grants.md) | `/manager/account/batch_authorization`、`/manager/account/batch_authorization/permissions`、`/system/account/authdm/batch` |
| permissions | [我的权限与权限申请](management/permissions.md) | `/system/permission` |
| roles | [角色检索与查看](management/roles.md) | `/manager/role`、`/manager/role/:roleId/view`、`/system/role`、`/system/management/accounts/role`、`/manager/account/role` |
| role-resources | [创建角色与资源配置](management/role-resources.md) | `/manager/role/create`、`/manager/role/:roleId/edit` |
| audit-logs | [操作审计、SQL 审计与审计报表](management/audit-logs.md) | `/manager/logs`、`/manager/logs/sql`、`/manager/logs/report`、`/system/management/logs`、`/system/management/logs/operation`、`/system/management/logs/sql`、`/system/operation_log`、`/system/sql_log` |
| console-nodes | [控制集群](management/console-nodes.md) | `/data-access/deployment`、`/data-access/deployment/control`、`/dmmachine`、`/system/dmmachine` |
| worker-nodes | [工作集群与机器列表](management/worker-nodes.md) | `/data-access/deployment/worker`、`/data-access/deployment/worker/:clusterId`、`/data-access/cluster`、`/data-access/cluster/list/:clusterId`、`/dmmachine/list/:clusterId`、`/system/dmmachine/list/:clusterId` |
| commercial-plugins | [商业插件管理](management/commercial-plugins.md) | `/data-access/deployment/plugins`、`/data-access/cluster`、`/dmmachine`、`/system/dmmachine` |
| security-specs | [安全规则清单与详情](management/security-specs.md) | `/data-access/rules`、`/dmspeclist`、`/system/dmspeclist`、`/dmspec/:specId`、`/system/dmspec/:specId` |
| rule-scope | [规则设置、范围与脱敏](management/rule-scope.md) | `/system/dmspec/:specId/rule/:ruleId/detail`、`/system/dmspec/:specId/rule/:ruleId/range`、`/dmspec/:specId/rule/:ruleId/range`、`/dmspec/:specId/rule/:ruleId/detail` |
| rule-templates | [规则模版](management/rule-templates.md) | `/data-access/rules`、`/data-access/rules/create`、`/data-access/rules/detail/:id`、`/dmrulelist`、`/dmrule/create`、`/dmrule/detail/:id`、`/system/dmrulelist`、`/system/dmrule/create`、`/system/dmrule/detail/:id` |
| query-parameters | [旧版查询参数配置](management/query-parameters.md) | `/system/user/config` |
| preference-account | [账号安全偏好](management/preference-account.md) | `/settings/preferences`、`/system/preference` |
| preference-cicd | [CI/CD 偏好](management/preference-cicd.md) | `/settings/preferences`、`/system/preference` |
| preference-export | [数据导出偏好](management/preference-export.md) | `/settings/preferences`、`/system/preference` |
| preference-query | [数据查询偏好](management/preference-query.md) | `/settings/preferences`、`/system/preference` |
| preference-approval | [工单偏好](management/preference-approval.md) | `/settings/preferences`、`/system/preference` |
| preference-audit | [SQL 审计投递偏好](management/preference-audit.md) | `/settings/preferences`、`/system/preference` |
| ai-engines | [AI 引擎配置](management/ai-engines.md) | `/settings/ai` |
