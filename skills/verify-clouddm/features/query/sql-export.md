# 导出查询结果与下载

检查导出列和范围，并在生成文件前关闭弹窗。

## Sub-features

- `sql-export` 导出字段、单页范围与取消流程。
- 扩展复测。验证导出完成后“下载文件”文件名确认弹窗、默认/自定义主体名与固定后缀、下载审计记录（操作资源与 `originalFileName`）、非法字符与边界、防重复点击、多结果页签隔离、失效恢复与导出权限限制。

## How to get to it (user POV)

打开 `/#/sql`，展开 `codex_mysql` 并双击 `codex_lab`。输入 `SELECT id,label FROM codex_lab.probe WHERE id=1;`，点击“执行”。在含 `cloudcheck` 的结果上点击“导出”，切换到“单页导出”。

## Driving it with Playwright

Preconditions: 本轮实例 `codex_mysql` 可用，测试库 `codex_lab` 内 `probe` 表有记录 `(1, cloudcheck)`，账号具备相应操作权限。

- **运行。** `"$S/scripts/verify" "$BUILD" sql-export`
- **核验。** 脚本确认列清单含 `label`，记录 `page-export`，关闭弹窗，检查无导出进度并记录 `cancelled`。
- **扩展回归（下载文件名弹窗、自定义名称与审计）。**
  - 执行 `SELECT 1 AS id, 'download_name_test' AS value` 并导出至 100%，点击右下角“下载”：打开“下载文件”弹窗（仅含文件名输入、取消、下载，无直接下载发生），输入框回显非空服务端随机主体名，右侧固定展示格式后缀且不可编辑。
  - **默认名与自定义名：** 不改名点击“下载”期间按钮 loading 且禁重提，成功后弹窗关闭，下载文件名等于回显主体名 + 固定后缀且内容含查询行；改主体名为 `query-result-下载测试` 下载，核对 `downloadResult` 请求体 `downloadFileName`、本地文件名及内容一致，且页签保持完成态可再次下载。
  - **审计核对：** 进入操作审计筛选“下载查询结果”，核对本条操作资源为用户确认的完整文件名（`query-result-下载测试.<ext>`），详情唯一信息同时包含本次 `resultId`、同一 `downloadFileName` 及首次回显的 `originalFileName`（审计导出亦以用户确认完整文件名为操作资源）。
- **扩展回归（校验边界、并发、多页签、失效与权限）。**
  - **非法与 Unicode：** 空白报“文件名不能为空”，`.`、`..`、`query/result`、`query\result`、`query*result` 报“文件名包含非法字符”，不发请求、改输入即清错误；`  查询结果 2026 数据  ` 自动裁剪首尾空格保留中间空格与中文并维持原后缀；`1024×768` 与 `150%` 缩放下超长名框内滚动，后缀与按钮不溢出。
  - **防重与生命周期：** 合法名快速双击下载并在 loading 期间按 Enter 仅发一次请求与下载、取消按钮禁用；修改为 `discarded-name` 后取消再重开恢复服务端默认随机名；两个导出完成的结果页签分别打开弹窗各自回显对应任务默认名、不串任务 ID。
  - **失效恢复与权限：** `downloadResult` 返回 500 或缓存淘汰失效时不生成有效文件、弹窗保持打开且退出 loading，重新查询导出可成功下载；无 `DM_QUERY_EXPORT` 权限账号被阻止生成导出任务，无法经弹窗触发下载。测试后删除本地测试下载文件。

## Gotchas

- 脚本覆盖配置与取消。没有文件、行内容及审计证据时不可判下载成功。
- HANA 逐行 SQL 导出回放与 OpenSearch 跨页/`_routing` 导出专项另见[SAP HANA 实例配置](ds-hana.md)和[OpenSearch 实例配置](ds-opensearch.md)。
