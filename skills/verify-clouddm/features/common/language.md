# 登录语言

切换中英文并验证刷新后的语言。

## Sub-features

- `language` 选择 English，刷新后核对 Welcome back，再切回中文并刷新，核对“欢迎回来”。

## How to get to it (user POV)

在登录页点击标志旁边的语言菜单。

## Driving it with Playwright

Preconditions: 空白浏览器上下文，初始为中文。

- **执行。** 运行 `"$S/scripts/verify" "$BUILD" language`。核对 `language-` 开头的截图与 ARIA 快照，按上述动作逐项检查结果。
- **英文实例列表与环境列。** 切为 English 后 `/#/datasource` 标题为 `Instances`，列名依次为 `DataSource`、`Environment`（中文“环境”，位于数据源与网络地址之间，直接展示 `listByCondition` 返回的 `dsEnvName`，空值留空不伪造默认/生产）、`Host`、`Operation`；操作按钮为 `Test`（首字母大写）、`Modify`、`Delete`。列表分“类型”（图标，悬停显数据库类型名）与“名称”两列，无厂商/类型副标题，行内容区最小高度 `48px`；搜索、分页、刷新及重进后环境归属不错位；长环境名在 `1440×900`、`1024×768`、`390×844` 下省略且桌面悬停可读，不挤压其他列。
- **英文动态表单与语言契约。** `POST /api/entry/datasource/fetchDsConfig` 携带 `Accept-Language: en-US`，新增（`General`/`Options`/`SSH/SSL`/`Advanced`）和编辑（回填非敏感值，底部按钮 `Test Connection`/`Submit`）的面板、字段标签、说明、校验、选项及条件展开子字段均无中文（重点核对 Oracle 的 PDB 与过滤系统 Schema 文案）。快速中英来回切换、刷新、浏览器前进/后退及 `fetchDsConfig` 失败恢复后均维持英文无中文闪回；无管理权限只读账号显示英文列表且隐藏/拒绝 `New`/`Modify`/`Delete` 与表单路由。
- **新增弹窗部署分类与目录过滤。** 左侧七分类顺序固定为自建、阿里云、腾讯云、华为云、亚马逊云、谷歌云、微软云（默认自建，桌面左栏宽 `128px`、卡片高 `40px`），仅展示当前已加载且在 `DataSourceType.deployTypes` 声明对应部署类型的连接器原名（无 RDS/Aurora 别名；Hologres/MaxCompute/AnalyticDB MySQL 仅阿里云，OpenSearch 开源在自建、云版在亚马逊云/华为云；微软云含 MySQL/PG/SQL Server/Redis，谷歌云含 MySQL/PG/SQL Server/Redis/Valkey/Kafka，腾讯云含 MySQL/PG/SQL Server/ClickHouse/Redis/MongoDB/Kafka/ES，华为云含 MySQL/PG/SQL Server/MariaDB/GaussDB/Redis/MongoDB/Kafka/ES/OpenSearch）。右侧 `AppPageTabs` 按 `classify` 提供全部/RDB/CACHE/DOCUMENT/MQ/SEARCH 筛选，与部署类型、关键词联合过滤；无匹配显“暂无数据”并禁用确认；切分类清空已选并禁用确认，悬停浅绿不启用确认、点击深绿才启用，取消重开恢复全部分类与原表单类型。
- **部署类型持久化与响应式。** 表单分行显示“部署类型”（带对应图标）与“数据源类型”，保存经 `configMap.deployType`（如 `MICROSOFT_AZURE_CLOUD_HOSTED`、`GOOGLE_CLOUD_HOSTED`、`TENCENT_CLOUD_HOSTED`、`HUAWEI_CLOUD_HOSTED`，存量默认自建）持久化，`dataSourceType` 连接器不变；编辑页从配置接口回填部署类型且不可切换类型，不回写部署类型到 URL；选择弹窗支持 Tab/Enter/Space 键盘操作，在 `1440×900`、`1024×768`、`390×844` 及深浅主题下无溢出与亮白描边。

## Gotchas

语言切换可能引发重新加载。测试动态表单时不提交共享实例；新增云分类复用连接器不等于已验证真实云实例连通性，缺少只读账号、失败模拟或构建产物未同步时记录覆盖缺口。
