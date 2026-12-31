# SQL 审计投递偏好

管理员查看 Kafka 插件状态和连接配置，管理 TLS 信任库。

## Sub-features

- `preference-audit-1` 投递开关、地址、主题和认证方式
- `preference-audit-2` TLS 证书选择、替换、保留与移除

## How to get to it (user POV)

设置 → 偏好设置 `/#/settings/preferences` → SQL 审计。

## Driving it with Playwright

Preconditions: 可读取偏好配置，使用无真实凭据的新装环境。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" preference-audit`。核对 `tab=sql-audit`、“Kafka 投递”分区及插件状态提示，刷新后检查页签与分区。
- **协议切换与 Truststore 生命周期。** 在已加载 Kafka 外发插件的隔离环境（保持投递开关关闭）：
  - 切换 `SASL_SSL` / `SSL` 显示“Truststore 证书”（初始“未配置”，提示“支持 PKCS12 文件”）与“Truststore 密码”；切回 `PLAINTEXT` 收起两项，“取消”恢复原配置。
  - `SASL_SSL` 下证书和密码留空可直接保存（仍显示“未配置”）；选中 `.p12`/`.pfx` 证书后显示“已选择新文件”并启用密码输入，单次提交发送专用 multipart 请求 `upsertSqlAuditExportConfig`（含 `config`、`trustStoreFile`、`trustStorePassword`），刷新后显示“已配置”和“替换信任库”且不暴露文件名、证书内容或密码。
  - 已有证书时仅改 Topic 保存保留原证书；通过“替换信任库”仅更新证书；点击“移除证书”显示“保存后移除证书”，“撤销移除”可回退草稿，保存后移除证书并恢复“未配置”；其他偏好页签（如“数据查询”）仍走 JSON `upsertUserConfigs` 互不干扰。
- **文件、密码边界与错误重试。** 信任库仅支持 `.p12`/`.pfx` 且上限 `10 MiB`：空文件、损坏 `.p12`、超过 `10 MiB` 均保存失败并退出加载态，刷新后已保存配置不变，“取消选择”清理草稿；零长度密码的 PKCS12 留空密码可直接保存为“已配置”；替换时输入错误密码报解析错误、保留服务端旧证书并允许用同一文件草稿修正密码重试，成功后密码框清空并禁用。
- **草稿、并发、权限与窄屏。** “取消选择”或切换页签点“丢弃并继续”后返回均显示已保存状态、清空文件与密码草稿且无其他变更时保存禁用；连续点击“保存”在加载态下只发起一次提交。未加载插件时提示不可用并禁用开关、Kafka 字段及 Truststore 操作；仅具备查看权限的只读账号可见状态但编辑与保存不可用。`<768px` 视口下表单单列展示，证书状态、替换与保存按钮均无横向溢出。

## Gotchas

- 脚本不保存投递配置、不发送消息；缺少插件时仅检查可读状态，不能认定 TLS 投递可用。
- 测试用 PKCS12 证书与密码须在临时目录生成并在完成后移除信任库、重置 Kafka 字段与删除临时文件。
