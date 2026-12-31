# 子账号管理

管理员创建本地子账号、按账号检索，并通过修改窗口确认已保存的身份。

## Sub-features

- `accounts-1` 添加、检索与分页
- `accounts-2` 资料修改、角色、启用与解锁
- `accounts-3` 删除拦截、失效 MFA 和 OpenAPI 凭据权限

## How to get to it (user POV)

管理 → 账户 `/#/manager/account`。旧入口 `/#/system/account`、`/#/system/management/accounts`、`/#/system/management/accounts/account` 应进入同一列表。

## Driving it with Playwright

Preconditions: 隔离主账号可创建子账号，至少一个可分配角色，名额充足。

- **脚本。** 执行 `"$S/scripts/verify" "$BUILD" accounts`。选择“添加账号”，填写随机登录账号和临时密码，分配角色。待创建接口成功，查询完整账号，检查修改表单，取消并刷新，核对 `filtered` 和 `reloaded`。
- **角色下拉与删除拦截。** 创建/修改子账号弹窗的角色下拉中，内置角色显示国际化别名，自定义角色显示真实 `roleName`（非数字 ID，无 `toLowerCase`/Vue 更新报错；另见[角色检索与查看](roles.md)）。名下仍有个人脚本、正常/已归档发布流或未结束工单（含权限工单）时，点击“删除”拦截并提示“此账号还有 N 项资源待交接。请先处理，再删除账号。”，点“去移交”带顶部提示进入移交弹窗；全部移交后弹出“确定删除该账号吗?”确认框；离线检查失败不得弹出删除确认（完整移交断言见[子账号资源移交](resource-transfer.md)）。
- **联系方式变更保留 TOTP。** 对 `useMfa=true` 且 `mfaStatus=ACTIVE`（覆盖 `EMAIL`/`PHONE`/`ACCOUNT` 标识）的隔离账号：本人于 `/#/settings/profile` 修改邮箱/手机号或重置 AK/SK，或管理员在不重置密码前提下修改登录账号/邮箱/手机号（含三项同改），均不弹出“MFA 失效确认”、请求不带 `confirmMfaInvalid`、当前会话不退出，刷新后 MFA 仍 `ACTIVE`，下次登录仍需原认证器验证码；非法或重复联系方式保存失败且不改变资料与 MFA。
- **失效 MFA 管理员恢复。** 隔离账号 `useMfa=true` 且 `mfaStatus !== ACTIVE` 登录进入提示页：仅展示联系管理员说明、恢复状态检查（调 `/loginMfaRecoveryStatus`，返回 `recoveryRequired: true` 且不签发会话）和重新登录按钮，无验证码输入、“稍后处理”或个人资料入口，在 `390×844`/`1440×900` 与暗色主题下无遮挡。管理员修改弹窗仅对满足条件且非本人账号显示“重置失效 MFA”，确认后调 `/api/entry/user/manager/resetInvalidMfa`（快速双击仅一次在途请求，关闭/切换弹窗不串改其他账号），清空 `useMfa=false` 与 `mfaStatus` 并撤销目标全部会话而不影响管理员本人。预认证回调参数与 `completionToken` 自动离开地址栏，补全表单提交 `completionToken`（不发旧 `token`），刷新丢状态或接口失败均回到登录。
- **会话失效、续期与登出。**
  - 仅修改密码、禁用、删除、MFA 启用/重置/关闭撤销目标全部会话（管理员改他人密码不影响自身）；联系方式、角色、AK/SK 变更保留现有会话。
  - 同浏览器多标签页共享登出失效，不影响另一独立设备；管理员改密后另一设备刷新须重新登录。
  - 默认会话窗口 24h、续期阈值 6h、最长寿命 `0`：鉴权 HTTP 轮询在剩余 `≤6h` 时顺延至 `now+24h` 并刷新 Cookie，剩余 `>6h` 不重复写库；显式配置上限（如 `604800`）时以绝对期限封顶；已过期/已撤销/鉴权失败/登出/WebSocket 活动均不续期。密码过期时的会话与两阶段登录边界见[账号安全偏好](preference-account.md)。
  - OIDC 登出仅当本次登录方式与账号绑定方式均为 OIDC 时先撤销本地会话再跳转 IdP 登出端点并返回当前部署首页（尊重前缀）；同一账号本地密码登录退出仅回 CloudDM 登录页。
- **OpenAPI AK/SK 凭据。** 账号行“AK/SK”弹窗点击“获取 AK/SK”展示只读 `AccessKeyId`、默认遮盖的 `SecretKey` 及“复制” JSON；取消重置保留原凭据，确认重置后旧凭据立即返回 `401 UNAUTHENTICATED`，新凭据可用。该入口需独立功能权限“OpenAPI 凭据管理”（含子账号查看）且目标角色在操作者可分配范围内；仅含“子账号管理”时隐藏入口并拒绝接口；只读账号（无 `RDP_AUTH_MANAGE`/`RDP_USER_MANAGE`）账号列表无添加/修改/删除入口。
- **移除操作密码、初始化与路由鉴权。** 即使保留旧配置 `clougence.rdp.console.oppassword=true` 也不弹出操作密码框、不返回 `498`/`499`、全局配置不含 `authOpPassword`，历史 `UPDATE_ACCOUNT_OP_PWD` 审计仍显示“更新账户操作密码”；空库初始化不再含 JWT 密钥输入框。编码路径、矩阵参数、重复斜杠、点路径等变体访问 `/api/entry/*`（匿名 `401`）、`/api/open/*`（缺签名 `499`）、`/api/mcp/clouddm` 及旧前缀均不可绕过鉴权或取得业务数据；完整模式不暴露 `/api/entry/init/defaultConfig`；前缀部署（如 `/clouddm/`）下静态资源、HTTP 与 WebSocket（`/clouddm/api/entry/ws/channel`，仅带语言参数；1008 停止重试，撤销后跨节点推送 30s 内停止）路径一致。

## Gotchas

- 凭据只在内存中使用，禁止记录创建请求、填写后的密码、Cookie/Token、认证器密钥或完整 AK/SK。
- 会话、MFA、初始化及前缀代理验证须在独立元数据库与隔离服务进行，禁止修改共享库账号或会话字段。
