# Halo 数据源添加

## Purpose

验证 Halo 作为独立数据源类型出现在类型选择器中，显示名和图标正确，新增页默认端口为 1921、驱动为 Halo JDBC Driver 1.0.16.1，并展示 SSL、SSH 与事务选项。

## Scope

- 页面与路由：实例列表 `/#/datasource`、新增数据源 `/#/datasource/add?dsType=Halo`。
- 入口：实例列表“新增”按钮和数据源类型选择弹窗。
- 关联接口与状态：全局设置 `dsSupportNames`、`dsSettingDef.Halo`，`driverFamilyMap`。
- 关联源码：`frontend/src/components/function/CustomIcon.vue`、`frontend/src/views/dataSourceGroup.json`、`backend/clouddm-plugins/clouddm-ds/ds-halo/`。
- 不覆盖：真实 Halo 连接测试、保存实例、SQL 查询结果内容、补全和转换表 DDL（这些依赖可连通的 Halo 实例）。

## Preconditions

- 本地 Alone 可通过 `http://localhost:8222` 访问，或前端 `npm run serve:dm` 代理到该后端。
- 使用已登录且拥有实例查看、新增权限的测试账号。
- 后端已加载 `ds-halo` 插件（`~/clouddm/plugins/ds-halo-lib.jar`）。
- Halo JDBC 驱动可通过 Maven 坐标 `com.halodbtech:halo:1.0.16.1` 在线下载；离线环境需将 `halo-1.0.16.1.jar` 放置到后端运行目录的 `data/alone/drivers/Halo JDBC Driver/1.0.16.1/` 下。
- 本流程默认不提交新增数据源。若执行了连接测试或保存，必须在 Cleanup 中删除。

## Test Data

| 编号 | 数据说明 | 构造方式 | 唯一标识 | 清理方式 |
|---|---|---|---|---|
| HALO01 | Halo 类型选择 | 类型选择弹窗中选择 Halo | 不适用 | 无需清理 |
| HALO02 | 默认连接字段 | 进入新增页后查看端口、JDBC 驱动、SSL 选项 | 不适用 | 关闭新增页即可 |

## Suites

### HALO-SMOKE-01 类型选择器可见

- 风险/目的：P0，确认 Halo 出现在添加数据源类型列表并带有图标。
- 初始路由与状态：已登录，位于 `/#/datasource`。
- 测试数据：HALO01。
- 准备方法：无需准备。
- @Browser 操作：
    1. 点击“新增”，打开类型选择弹窗。
    2. 在列表中找到 Halo。
- 预期结果：
    1. 类型名显示为 `Halo`。
    2. 图标可见且不是空白占位，也不是通用默认图标。
- 恢复/清理：关闭类型选择弹窗。

### HALO-MAIN-01 新增页默认值

- 风险/目的：P0，确认默认端口、JDBC 驱动与 SSL 模式。
- 初始路由与状态：从类型选择确认后进入 `/#/datasource/add?dsType=Halo`。
- 测试数据：HALO02。
- 准备方法：无需准备。
- @Browser 操作：
    1. 查看端口输入框的默认值。
    2. 查看驱动下拉框。
    3. 展开安全类型与 SSL 模式选项。
- 预期结果：
    1. 端口默认为 `1921`。
    2. JDBC 驱动为 Halo JDBC Driver，版本 `1.0.16.1`。
    3. “默认数据库”输入框预填 `halo0root`，不是必填项。
    4. 安全类型可选 无 / 仅用户名 / 用户名密码；SSL 模式可选 TRUST / CA / CLIENT_CERT。
    5. 页面无 Console 报错，表单无遮挡或溢出（1440×900 与 1024×768）。
- 恢复/清理：离开新增页，不保存。

### HALO-LIFECYCLE-01 离开后重新进入

- 风险/目的：P1，确认路由参数驱动类型选择，不残留上一次选择。
- 初始路由与状态：`/#/datasource`。
- 测试数据：HALO02。
- 准备方法：无需准备。
- @Browser 操作：
    1. 直接访问 `/#/datasource/add?dsType=Halo`。
    2. 浏览器后退回到列表，再前进。
- 预期结果：
    1. 两次进入新增页后，所选类型均为 Halo，端口仍为 `1921`。
- 恢复/清理：离开新增页，不保存。

## 不适用套件

- Boundaries、Extreme、Repeat And Concurrency、Failure And Recovery、Permission、State Consistency：本流程只读新增页默认值，不提交表单，也不修改服务端状态；新增数据源的通用保存、连接失败与权限路径由 [`driver_default_selection.md`](driver_default_selection.md) 和 [`test_connection.md`](test_connection.md) 覆盖，待有可连通的 Halo 实例后再补充 Halo 专属场景。

## Cleanup

1. 不保存未完成的新增数据源。
2. 若误保存，删除该 Halo 实例。

## Skip Conditions

- 后端未加载 `ds-halo` 插件时跳过，并记录覆盖缺口。
- 没有可连通的 Halo 实例时，SQL 工作台、补全和转换表 DDL 场景跳过；没有替代验证方式，记录为覆盖缺口。
