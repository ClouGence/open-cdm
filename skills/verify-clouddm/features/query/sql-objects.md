# 对象树与元数据

按名称筛选对象，刷新后验证真实表仍在。

## Sub-features

- `sql-objects` 空列表、精确目标和刷新后的对象名称。
- 扩展复测。覆盖工作台全入口右键菜单统一样式/深浅主题/“申请权限”跳转与“属性”移除、数据源分类元数据（`DsConfig.classify`）与快捷查询模板替换，以及 MySQL 函数索引元信息详情。

## How to get to it (user POV)

打开 `/#/sql`，展开 `codex_mysql` 并双击 `codex_lab`。在对象列表中搜索 `probe`，使用对象刷新按钮。

## Driving it with Playwright

Preconditions: 本轮实例 `codex_mysql` 可用，测试库 `codex_lab` 内 `probe` 表有记录 `(1, cloudcheck)`，账号具备相应操作权限。

- **运行。** `"$S/scripts/verify" "$BUILD" sql-objects`
- **核验。** 脚本先搜索不存在的表，要求数量为零。再搜索 `probe`，刷新后等忙碌状态结束并复核表名，检查 `no-match`、`filtered` 与 `reloaded`。
- **扩展回归（工作台右键菜单样式、动作与深浅主题）。**
  - 依次右键数据库根节点、Schema 节点、表对象、查询页签、结果页签与结果数据行：所有入口统一最小宽 `176px`、项最小高 `36px`、内边距 `8px 16px`、图标占位宽 `28px` 对齐文字、分隔组上下留白 `4px`；非禁用项悬停手型光标与选中底色，桌面/平板靠近边缘自动避让展开、文案不换行不截断。
  - 表对象右键菜单**不显示**“属性”，点击“获取DDL语句”等非写入动作触发一次并可正常关闭重开；带申请权限的子账号右键普通表点“申请权限”进入 `/#/system/permission?type=apply`（携带层级与目标表参数、不自动勾选或提交，返回后可再次打开，不存在/不可见目标报资源不可用且不误选相邻表）。
  - 深浅主题及 `1440×900`/`1024×768`/`390×844` 下检查：深色菜单普通/悬停/按下/展开文字均为可读亮色（非近黑文字），刷新/删除图标保留语义色，禁用项保持弱化、禁止光标且悬停无高亮底色，分隔线清晰可辨；浅色保持原有配色。
- **扩展回归（数据源分类与快捷查询模板）。**
  - 核对 `DsConfig.classify` 来自 `DataSourceType.getClassify()`，枚举 `DsClassify` 序列化为字符串 `RDB`/`CACHE`/`DOCUMENT`/`MQ`/`SEARCH`（Etcd 为 `CACHE`）。
  - 在隔离关系型实例双击测试表生成快捷查询：替换真实表名与 Schema，无 `%%TABLE%%`/`%%SCHEMA%%` 残留、正常读取记录且不误入键值模板分支；Etcd/Redis/Valkey 键值快捷查询见[Etcd 实例配置](ds-etcd.md)、[Redis 实例配置](ds-redis.md)、[Valkey 实例配置](ds-valkey.md)；MySQL 8.0.13+ 函数索引与混合索引详情回归见[自建 MySQL 实例配置](ds-mysql.md)。

## Gotchas

- 对象类型受权限和插件能力控制。不要执行清空、删除等危险操作，菜单样式验证仅用 `Escape` 关闭或点复制/获取 DDL 等只读动作。
- 窄屏（390px）若受工作台最小宽度限制，只验证菜单自身尺寸未被压缩且无新增错位。
