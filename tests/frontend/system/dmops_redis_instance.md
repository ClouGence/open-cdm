# DmOps Redis 实例同步、列表与注册

## Purpose

验证运维控制台能够同步阿里云 Redis 实例，并按 Redis 的字段语义展示列表、筛选和注册入口。重点防止：同步范围与账号配置不一致、地域筛选展示云侧全量地域、Redis 显示 RDS 的 CPU/磁盘口径、无法按 Redis 资源类型注册 CloudDM 数据源、注册成功后状态回写到错误资源行。

## Scope

- 页面与路由：`/dmops/accounts`、`/dmops/instance`
- 入口：运维控制台 → 账号管理“同步实例”；实例列表资源类型下拉
- 关联接口与状态：
  - `POST /v1/cloud/accounts/{account_id}/sync`
  - `GET /v1/cloud/accounts/{account_id}/regions`
  - `GET /v1/instances?resource_type=RDS_INSTANCE|REDIS_INSTANCE`
  - `GET/POST /v1/instances/{instanceId}/register-ds/{prefill|test|submit}`
- 关联源码：
  - 后端：`dmops/app/adapter/aliyun/redis.py`、`cloud_account_service.py`、`instance_service.py`、`ds_register_service.py`
  - 前端：`frontend/src/views/dmops/InstanceList.vue`、`components/RegisterDsModal.vue`、`services/http/dmops.js`
- 不覆盖：阿里云 API 服务端故障、Redis 详情页（后续设计）、CloudDM 数据源管理完整性

## Preconditions

- 浏览器：使用 [@Browser](plugin://browser@openai-bundled) 内置浏览器，并确认已登录账号
- 服务地址与依赖服务：本地 Console、Sidecar、DmOps、MySQL；账号已配置阿里云 AK 且启用
- 所需账号角色与权限：能访问运维控制台
- 稳定初始状态：至少一个含 Redis 实例的阿里云账号；账号 `sync_regions` 已按测试需求配置
- 允许的数据写入范围：`ops_resource` 中该账号的 RDS/Redis 资源同步记录，以及注册成功的 `cdm_ds_id` 回写

## Test Data

| 编号 | 数据说明 | 构造方式 | 唯一标识 | 清理方式 |
|-----|------|------|---------|------|
| D01 | Redis 实例 | 账号配置地域内任一 Redis 实例 | instance_id | 保留同步记录 |
| D02 | 同步地域配置 | 账号管理编辑为默认地域、逗号分隔地域或 `all` | sync_regions | 恢复原值 |
| D03 | Redis 默认凭证 | 配置管理新增或更新 `redis_default_u_p` | config_key | 恢复原值 |

## Suites

### REDIS-SYNC-01 同步 Redis 实例

- 风险/目的：P0，账号同步范围包含 Redis
- 初始路由与状态：`/dmops/accounts`，已选择测试账号
- 测试数据：D01、D02
- @Browser 操作：
    1. 点击账号操作列“同步实例”，等待结果
    2. 查看 DmOps 日志
- 预期结果：
    1. 同步结果不报错，日志显示 RDS 与 Redis 同步均完成
    2. 日志中 Redis 调用范围与账号默认地域 + 同步地域配置一致
- 恢复/清理：无需清理

### REDIS-SMOKE-02 资源类型切换

- 风险/目的：P0，RDS 与 Redis 独立筛选
- 初始路由与状态：`/dmops/instance`
- 测试数据：D01
- @Browser 操作：
    1. 默认进入页面，观察列表
    2. 将资源类型下拉切换为 Redis
- 预期结果：
    1. 默认显示 RDS，列头为“磁盘水位”
    2. Redis 模式显示 Redis 实例，列头为“内存水位”
    3. Redis 实例名称不跳转详情页

### REDIS-MAIN-03 Redis 字段展示

- 风险/目的：P0，Redis 字段语义正确
- 初始路由与状态：`/dmops/instance`，资源类型 Redis
- 测试数据：D01
- @Browser 操作：
    1. 查看 Redis 行的实例规格与内存水位
    2. 打开地域筛选下拉
- 预期结果：
    1. 实例规格显示内存容量，例如 `1 GB`
    2. 内存水位显示百分比与 `used / capacity`
    3. 地域下拉只显示该账号本地实际已有资源地域

### REDIS-MAIN-04 注册弹窗预填

- 风险/目的：P0，Redis 注册契约正确
- 初始路由与状态：`/dmops/instance`，资源类型 Redis
- 测试数据：D01、D03
- @Browser 操作：
    1. 点击 Redis 行“注册到 CloudDM”
    2. 观察弹窗字段
- 预期结果：
    1. 地址为 Redis 连接地址，端口为实例端口（默认 `6379`）
    2. 数据库类型显示 `Redis · Jedis 7.4.1`
    3. 账号密码来自 `redis_default_u_p`；未配置时为空，可手填
    4. 数据源名称默认为 `{region}/{level}/{instance_name}`

### REDIS-STATE-05 注册状态回写

- 风险/目的：P0，注册成功后行状态一致
- 初始路由与状态：Redis 注册弹窗已补齐有效账号密码
- 测试数据：D01
- @Browser 操作：
    1. 点击“测试连接”
    2. 测试通过后点击“提交新增”
    3. 刷新实例列表
- 预期结果：
    1. 测试通过后提交按钮可用
    2. 提交成功后该 Redis 行显示已注册数据源 ID
    3. 刷新后状态不回退；同 host 已有数据源时提示复用
- 恢复/清理：测试数据源可保留，或由数据源管理员按团队流程删除

### REDIS-BOUND-06 默认凭证异常

- 风险/目的：P1，配置格式错误提示明确
- 初始路由与状态：配置管理 `redis_default_u_p` 值为非法 JSON
- 测试数据：D03
- @Browser 操作：
    1. 打开 Redis 注册弹窗
- 预期结果：
    1. 弹窗加载失败并提示配置值不是合法 JSON
    2. 修正配置后重新打开可正常预填

### REDIS-FAIL-07 同步部分地域失败

- 风险/目的：P1，单地域失败不阻断其他地域
- 初始路由与状态：配置多个同步地域，其中一个地域无权限或异常
- 测试数据：D02
- @Browser 操作：
    1. 点击“同步实例”
    2. 检查同步结果与日志
- 预期结果：
    1. 正常地域实例仍完成同步
    2. 同步状态包含失败信息，页面不白屏

## Cleanup

1. 恢复账号 `sync_regions` 原值。
2. 恢复或删除测试用 `redis_default_u_p` 配置变更。
3. 若团队要求，删除测试注册的 Redis 数据源。

## Skip Conditions

- 无 Redis 实例：`REDIS-MAIN-03/04/05` 标记 SKIP，改由 Python 单测覆盖表结构、请求体和回写断言。
- 无可写测试 Redis 凭证：`REDIS-STATE-05` 停在测试连接失败，不执行提交。
- 云 API 不允许模拟错误：`REDIS-FAIL-07` 只验证真实部分失败，不能构造指定错误时说明覆盖缺口。
