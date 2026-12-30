## 新增

- 新增 SQL 工单数据导入，支持将 CSV、JSON、XLSX 文件中的字段映射到目标表，也可直接上传 SQL 脚本。审批人可预览待执行的 SQL（[PR #547](https://github.com/ClouGence/open-cdm/pull/547)）。
- 新增 SQL 工单数据导出，支持将一条或多条只读查询的结果导出为 CSV、JSON、XLSX 或 SQL 文件。申请人可逐条查看进度并下载结果（[PR #529](https://github.com/ClouGence/open-cdm/pull/529)）。
- 新增 SQL 工单数据回滚备份功能。启用数据回滚插件后，可在事务提交后生成回滚 SQL，设置备份保留时长，并从备份创建回滚工单（[PR #537](https://github.com/ClouGence/open-cdm/pull/537)）。
- 新增 SQL 工单目标筛选。子账号创建工单时，系统按角色资源范围列出可选的数据源、数据库和 Schema（[PR #541](https://github.com/ClouGence/open-cdm/pull/541)）。
- 新增 SQL 审计报表，可按小时和日期查看使用人数、SQL 执行次数、变更语句数和查询结果行数，并查看 SQL 执行次数最多的 10 个实例（[PR #533](https://github.com/ClouGence/open-cdm/pull/533)）。
- 新增 OpenAPI 插件的 MCP 网关，可独立启用 OpenAPI 和 MCP，为子账号管理 MCP 令牌，并在 SQL 审计日志中按请求来源筛选（[PR #534](https://github.com/ClouGence/open-cdm/pull/534)）。
- 新增数据查询页的实例信息复制选项，可将实例 ID、描述和地址复制为 JSON，供 MCP 工具使用（[PR #534](https://github.com/ClouGence/open-cdm/pull/534)）。
- 新增 OpenAPI V1 角色管理接口，支持查询角色及权限标签，创建、修改和删除自定义角色，以及配置角色的资源范围（[PR #542](https://github.com/ClouGence/open-cdm/pull/542)）。
- 新增 Sidecar 商业插件管理，可在部署管理中为 Console 和 Sidecar 节点指定插件版本、查看同步状态并重启节点（[PR #525](https://github.com/ClouGence/open-cdm/pull/525)）。
- 新增工作节点资源监控，可查看系统负载、CPU 使用率、JVM 内存和会话数（[PR #525](https://github.com/ClouGence/open-cdm/pull/525)）。
- 新增 MongoDB 过滤条件中的嵌套 `find` 查询支持，可将排序、限量和字段映射后的查询结果用于 `$in` 等条件，由社区贡献者 [@48N6E](https://github.com/48N6E) 提交，感谢贡献（[PR #451](https://github.com/ClouGence/open-cdm/pull/451)）。
- 新增 Halo 官方 JDBC 驱动 `1.0.16.1` 的在线下载支持，由社区贡献者 [@WJX20](https://github.com/WJX20) 提交，感谢贡献（[PR #540](https://github.com/ClouGence/open-cdm/pull/540)）。
- 新增 SQL 插件接口，支持直接分析已拆分的语句，MySQL 分析多语句脚本时可跳过重复拆句，由社区贡献者 [@Ciastekbatak](https://github.com/Ciastekbatak) 提交，感谢贡献（[PR #536](https://github.com/ClouGence/open-cdm/pull/536)）。

## 修复

- 修复数据查询页点击“确认”后未提交工单且没有提示的问题（[PR #523](https://github.com/ClouGence/open-cdm/pull/523)）。
- 修复子账号可越权终止、重试或跳过工单执行任务的问题（[PR #529](https://github.com/ClouGence/open-cdm/pull/529)）。
- 修复 `UPDATE` 和 `DELETE` 的 `WHERE` 子句在函数中引用列时，被安全规则误判为缺少条件的问题，由社区贡献者 [@SanzarRehman](https://github.com/SanzarRehman) 提交，感谢贡献（[PR #530](https://github.com/ClouGence/open-cdm/pull/530)）。
- 修复 MySQL 不区分表名大小写时，查询中的表名与实际表名大小写不同导致列信息查找失败的问题，由社区贡献者 [@therajchhetri](https://github.com/therajchhetri) 提交，感谢贡献（[PR #539](https://github.com/ClouGence/open-cdm/pull/539)）。
- 修复 MySQL 区分大小写时，仅大小写不同的库名或表名可能导致索引和约束信息混淆的问题（[PR #537](https://github.com/ClouGence/open-cdm/pull/537)）。
- 修复 PolarDB MySQL 无法切换自动提交模式的问题（[PR #547](https://github.com/ClouGence/open-cdm/pull/547)）。
- 修复删除一个飞书审批模板后，其他环境的有效模板也显示为已删除且无法刷新列表的问题，由社区贡献者 [@fengruiwd](https://github.com/fengruiwd) 提交，感谢贡献（[PR #527](https://github.com/ClouGence/open-cdm/pull/527)）。
- 修复旧版企业微信审批模板的字段错位问题，保留回滚 SQL 空字段以正确显示影响行数（[PR #537](https://github.com/ClouGence/open-cdm/pull/537)）。
- 修复自定义角色重命名后控制台仍显示旧名称的问题（[PR #542](https://github.com/ClouGence/open-cdm/pull/542)）。
- 修复通过 OpenAPI 删除数据源成功后，使用相同幂等键重试无法返回首次成功结果的问题（[PR #542](https://github.com/ClouGence/open-cdm/pull/542)）。
- 修复 SQL 工作台右键菜单被滚动条或面板分隔条遮挡的问题（[PR #534](https://github.com/ClouGence/open-cdm/pull/534)）。
- 修复返回 SQL 工作台后编辑器仍显示旧滚动条的问题（[PR #525](https://github.com/ClouGence/open-cdm/pull/525)）。
