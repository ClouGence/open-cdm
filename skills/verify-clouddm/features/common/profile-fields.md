# 个人联系方式与密码编辑

检查手机、邮箱和登录密码表单取消后保留原值。

## Sub-features

- `profile-fields` 分别点击三行编辑图标，等待输入框，点击取消，检查各行还原并核对旧链接重定向。

## How to get to it (user POV)

通过 `/#/userCenter` 和 `/#/system/profile` 打开个人资料。

## Driving it with Playwright

Preconditions: 本地账号，具备资料编辑按钮。

- **执行。** 运行 `"$S/scripts/verify" "$BUILD" profile-fields`。核对 `profile-fields-` 开头的截图与 ARIA 快照，按上述动作逐项检查结果。
- **账号标识变更保留 TOTP。** 在 `/#/settings/profile` 或管理员 `/#/manager/account`（不改密）修改已启用 `ACTIVE` MFA 账号（覆盖 `EMAIL`/`PHONE`/`ACCOUNT` 标识）的登录账号/邮箱/手机号或重置 AK/SK 时，不弹「MFA 失效确认」、请求不带 `confirmMfaInvalid`、当前会话不退出、刷新后 MFA 仍 `ACTIVE` 且下次登录原认证器验证码有效（认证器显示旧标识不算失效）；校验失败或重复保存不改状态。
- **失效 MFA 恢复与两阶段登录资格。** `useMfa=true` 且 `mfaStatus !== ACTIVE` 账号输密后停留在失效提示页（仅含联系管理员说明、恢复状态检查 `/loginMfaRecoveryStatus` 返回 `recoveryRequired: true` 且不签发会话、重新登录按钮；无验证码框、「稍后处理」或资料入口，`390×844`/`1440×900` 与暗色下无溢出）；非本人且具 `RDP_USER_MANAGE` 的管理员在编辑弹窗点「重置失效 MFA」确认后调 `/api/entry/user/manager/resetInvalidMfa`，清空目标 `useMfa`/`mfaStatus` 并撤销目标全部会话而不影响管理员自身会话（快速重复确认仅一次在途请求，关闭/切表不串号）。首次认证和 MFA 完成两阶段均校验密码过期与登录方式资格，任一阶段失效均拒签会话；预认证回调后地址栏立即清除挑战参数与 `completionToken`（补全表单提交 `completionToken`，不发旧 `token`）。
- **Web 会话撤销、续期、OIDC 登出与部署前缀。** 仅密码修改、禁用、删除、MFA 启用/重置/关闭撤销目标全部会话，联系方式/角色/AK-SK 变更保留会话；单设备登出仅撤销当前服务端会话（同浏览器多标签共享失效，其他设备不受影响），管理员改他人密码不踢出本人。默认 24h 窗口、6h 续期阈值、最长寿命 `0`（不因首次登录超 7 天清理，仅剩余 `<=6h` 的鉴权 HTTP 推进并刷新 Cookie，过期/撤销/无权限/密码过期 `queryLoginUser`/WebSocket 不续期）；显式设 `604800` 上限时推进不越界。仅本次登录与绑定均为 OIDC 时退出才先撤本地会话再跳 IdP 并回调部署首页（带前缀不跳根路径），同账号本地密码登录退出仅回 CloudDM 登录页。根路径与 `/clouddm/` 前缀下静态资源、Cookie 与 WebSocket（`/api/entry/ws/channel` 或 `/clouddm/api/entry/ws/channel`，URL 仅附语言参数）一致，断网可重连、`1008` 停重试、会话撤销后跨节点被动推送最迟 `30s` 停止。
- **移除操作密码、无 JWT 初始化与路由鉴权一致。** 保留旧 `clougence.rdp.console.oppassword=true` 也不再弹出操作密码框或返回 `498/499`，全局无 `authOpPassword`，升级删 `op_password`/`last_try_op_verify_time`/`op_verify_fail_count`/`op_locked` 列而保留 `UPDATE_ACCOUNT_OP_PWD` 历史审计（「更新账户操作密码」），未登录/无权限仍 `401/406`。初始化登录配置仅保留管理员账号、邮箱、密码，不含 `jwt.secret`/`APP_WEB_JWT`；完整业务模式不注册 `/api/entry/init/defaultConfig`；编码路径（如 `/api/%65ntry/...`、`/%61pi/entry/...`）、矩阵参数（`;x=1`）、多余斜杠、`.`/`..` 及旧 `/cloudcanal/console/api/v1/`、`/rdp/console/api/v1/`、原 `/api/mcp/clouddm` 变体均不得绕过 Web（匿名 `401`）或 OpenAPI（无签名 `499`）鉴权，且须核对 `success` 与业务数据而非仅看 HTTP `200`。
- **OpenAPI AK/SK 与自定义角色。** 子账号行内 **AK/SK** 获取后显示只读 `AccessKeyId` 与默认遮盖 `SecretKey`（可复制 JSON），取消重置保留原凭据，确认重置后旧凭据 `401 UNAUTHENTICATED`、新凭据生效；角色树 **OpenAPI 凭据管理** 独立可选（含子账号查看），仅具 **子账号管理** 的账号不可见且请求被拒，委派账号不可越权管理超出可分配范围的目标。无国际化别名的自定义角色在账号新建/编辑下拉中显示真实 `roleName`（非数字 ID），无 `toLowerCase` 错误。
- **资源授权布局、毫秒时间与 Kafka Topic。** `/#/system/account/authdm/:uid` 与 `/#/manager/account/batch_authorization/permissions` 在 `1512×982`、`1440×900`、`1209×786`、`1152×720`、`1008×655`、`960×600`、`390×844` 及 `1280/1024/768px` 断点正确重排（宽屏三列+拖拽分隔条、中等两列+选项下移两列、`<1024px` 上下布局、窄屏单列，无页面横向溢出，刷新/返回不残留列宽）。时间范围（永久/一天/一周/一月/一年/自定义）使用 `startTimeMs/endTimeMs` 毫秒整数或 `null`（不含旧字符串，含 `0` 毫秒边界，跨 UTC/Asia/Shanghai/America/New_York 时区 `Date.getTime()` 一致）。Kafka 实例展示独立「Topic 权限」（读取/管理，授权路径仅含 Topic 名，不与关系型「表权限」串用，实例读取权限正确继承）。只读账号即便 URL 带 `type=edit` 也不可编辑/预览/提交，无权限深链接拒绝访问。

## Gotchas

本项不提交联系方式或修改管理员密码。MFA、会话续期、OIDC、操作密码升级、路由编码与授权提交必须在隔离库和独立服务端口用专有测试账号复测，禁止读取真实 Cookie、Token、认证器密钥或修改共享账号；缺少 Provider、HTTPS 反代、双节点或可恢复隔离账号时明确记录跳过缺口。
