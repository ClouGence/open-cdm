# 实例列表与类型筛选

在类型选择器里筛选部署方式和数据库类别，空结果禁止提交。

## Sub-features

- `instance-catalog` 旧入口跳转、无匹配结果、类别切换和取消。
- 扩展复测。覆盖实例列表与动态表单中英文国际化、环境列与长名称响应式、云厂商部署分类与持久化契约，以及后端 `driverFamilies[].defaultVersion` 默认驱动选择。

## How to get to it (user POV)

从“实例”点击“新增”。兼容入口 `/#/dmdatasource` 和缺少类型的 `/#/datasource/add` 都应回到 `/#/datasource`。

## Driving it with Playwright

Preconditions: 有实例读取及新增权限。

- **运行。** `"$S/scripts/verify" "$BUILD" instance-catalog`
- **核验。** 脚本检查兼容跳转，输入不存在的类型，确认无结果且“确定”禁用，清空后依次切换六个类别并取消。核对 `legacy-list`、`no-match`、`categories`。
- **扩展回归（实例列表、环境列与中英文动态表单）。**
  - 切至 English：页面标题 `Instances`，列序 `DataSource`、`Environment`、`Host`、`Operation`，操作按钮 `Test`（首字母大写）、`Modify`、`Delete`；中文环境列名为“环境”，位于数据源与网络地址之间，直接展示 `listByCondition` 的 `dsEnvName`（无环境历史记录为空单元格，不伪造“生产/默认”）；搜索、清空、翻页、刷新后环境与实例保持匹配；长环境名省略且桌面悬停可读，在 `1440×900`、`1024×768`、`390×844` 不挤压其他列。
  - 英文下进入 MySQL 新增页与已有实例编辑页，遍历 `General`/`Options`/`SSH/SSL`/`Advanced` 及条件展开子字段与下拉项：请求头 `Accept-Language: en-US`，面板标题、标签、说明、校验与选项均无中文（编辑底部为 `Test Connection`/`Submit`，另验 Oracle 的 PDB 与过滤系统 Schema 英文文案）；快切中英文、刷新、前进后退及 `fetchDsConfig` 500 恢复后始终保持英文且旧响应不覆盖。无管理权限只读账号不显示 `New`/`Modify`/`Delete` 且拒进可提交表单。
- **扩展回归（部署分类与云厂商目录）。**
  - 新增弹窗左侧部署分类按序为“自建、阿里云、腾讯云、华为云、亚马逊云、谷歌云、微软云”（默认“自建”，左栏宽 128px、桌面卡片高 40px），右侧 `AppPageTabs` 为全部/关系型（RDB）/缓存（CACHE）/文档（DOCUMENT）/消息队列（MQ）/搜索引擎（SEARCH），读取 `dsSettingDef[dsType].classify` 与后端 `DataSourceType.deployTypes`。
  - 核对归属（未加载插件不显示）：Hologres/MaxCompute/AnalyticDB MySQL 仅在阿里云不在自建；OpenSearch 开源在自建且云端见于亚马逊云/华为云；微软云（MySQL/PG/SQLServer/Redis）、谷歌云（MySQL/PG/SQLServer/Redis/Valkey/Kafka）、腾讯云（MySQL/PG/SQLServer/ClickHouse/Redis/MongoDB/Kafka/ES）、华为云（MySQL/PG/SQLServer/MariaDB/GaussDB/Redis/MongoDB/Kafka/ES/OpenSearch）；直接用数据源名不用 Aurora/RDS 别名。
  - 组合过滤：部署类型 + 分类 Tab + 关键词（含首尾空格/大小写）共同生效，空结果显“暂无数据”且禁用确定；切分类清空卡片选中并禁用确定，仅悬停浅绿边框不启用确定，点击深绿边框才启用；取消重开默认“全部”并保留原表单类型。
  - 列表与持久化：实例列表“类型”（图标）与“名称”分列、无厂商副标题、行最小高 48px 垂直居中、悬停图标显类型名；表单分两行展示“部署类型”（带分类图标）和“数据源类型”，面包屑仅产品名。不同云厂商 MySQL 均持久化 `dataSourceType=MySQL` 并在配置 KV 存 `deployType`（如 `MICROSOFT_AZURE_CLOUD_HOSTED`/`GOOGLE_CLOUD_HOSTED`/`TENCENT_CLOUD_HOSTED`/`HUAWEI_CLOUD_HOSTED`，存量默认自建），编辑页回填部署类型且无切换按钮、不写 `deployType` 到 URL。深浅主题及 `1440×900`/`1024×768`/`390×844` 下键盘 Tab/Enter/Space 可达且无亮白描边或溢出。
- **扩展回归（后端默认驱动选择）。**
  - 以 MySQL（`versions` 同时含 `9.6.0` 和 `8.4.0`、`defaultVersion=8.4.0`）进入新增页：默认选中 `MySQL Connector/J / 8.4.0` 而非排序首项 `9.6.0`；返回列表重进或刷新前后与全局设置 `driverFamilies[].defaultVersion` 一致（前端无内置驱动清单）。
  - 边界：多家族中仅一家族声明 `defaultVersion` 时自动选中该家族与版本，切换他家族按其默认值或首项；隔离环境下无 `defaultVersion` 时回退首个家族的 `versions[0]` 不报错；无新增权限账号入口不可见或路由拒绝。删除流程只对本轮创建的废弃实例验证名称确认和列表回收。

## Gotchas

- 单独核对每个驱动家族默认版本、库名和云部署选项。类别切换不证明驱动已安装，云入口表示连接器复用而非已完成各云实库验收。
- 目标插件不提供空面板时不强行显示，只校验真实可见面板；测试期间不提交未完成表单，临时云实例测完按唯一前缀清理。
