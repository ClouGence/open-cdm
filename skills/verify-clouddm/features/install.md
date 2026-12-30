# 新装 CloudDM Alone

管理员在向导中指定 Console 实例 ID，初始化空库并首次登录。

## Sub-features

- `install-db` 测试专用空库连接。
- `install-id` 核对服务配置与确认页的 ID。
- `install-login` 重启后确认同一实例可用并登录。

## How to get to it (user POV)

在新服务打开 `/#/initialization`，依次经过数据库配置、登录配置、服务配置和确认配置。重启后从 `/#/login` 登录。

## Driving it with Playwright

Preconditions: `prepare` 成功，Docker 可启动 `mysql:8.0`，使用本轮数据库和账号。

- **检查目标。** 执行 `"$S/scripts/verify" "$BUILD" install`。确认主机、随机端口和库名对应本次容器，点击“测试连接”进入登录配置。
- **设置实例。** 保留账号 `admin`，填写随机密码，在“Console 实例 ID”输入本轮 ID，下一步核对确认页并点击“确认”。
- **确认生效。** 查看 `install-id`、`migrated`、`install-login` 和 `doctor`。配置仅含一条该 ID，迁移历史有成功记录且无失败行，重启后唯一 READY 节点的 ID 一致，页面显示账号 `admin`。
- **新装默认值与校验（Console / Alone）。** 未预设 `CONSOLE_INSTANCE_ID` 时，服务配置自动预填 `console-<UUID>` 且可编辑（Alone 该页仅显示实例 ID）；标签旁问号提示说明集群中每个 Console 实例必须使用不同 ID。将服务配置或确认页的 ID 清空或填入纯空白字符时，应显示必填/错误提示并停留当前步骤，空库不得被初始化；从确认页返回服务配置保留修改，刷新则回到数据库配置。
- **预设 ID 与冲突检测。** 通过 `CONSOLE_INSTANCE_ID` 预设时，服务配置预填该值；按预填值可完成初始化并登记该 ID，改为其他有效值提交应返回部署配置冲突且不初始化库表。
- **旧库升级多活迁移。** Alone 及 Console + Sidecar 旧库存在待执行 Flyway 多活迁移时，升级确认页无 ID 自动填 `console-<UUID>`、已有 ID 显示原值；空值或纯空白被拦截且不改写 Flyway 历史和本地配置；提交有效 ID 后保存配置、Flyway 成功、自动重启后 `/health/ready` 返回 `200`（Alone 完成内置 Worker 初始化，独立 Sidecar 重连并上报心跳）。

## Gotchas

库非空、端口不符、连接失败、没有重启标记或无法登录均判失败。另报迁移代码跳过的 SQL 错误。所有安装与升级复测必须使用隔离目录、独立端口和专用空库/测试库，结束后停服并回收临时库与账号；缺少隔离库或升级权限时仅验证表单校验并记录持久化/启动未覆盖。
