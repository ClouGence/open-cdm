# Open-CDM 工作约定

子目录的 `AGENTS.md` 优先。环境、构建、打包和命名见 [CONTRIBUTING.md](CONTRIBUTING.md#development-environment-setup)。命令从仓库根目录执行。

## 改动边界

- 先看现有实现和 diff，保留用户未提交的改动。不重排无关代码，不改依赖目录、生成物或构建输出。
- 以实际协议、权限和状态机为准，不猜业务含义。改字段、枚举、错误码或默认值时，联查 API、DAO、迁移、前端和测试。删除字段时清掉所有调用和 fallback。
- 只在真实边界校验输入。优先复用已有工具，短逻辑就地写，独立流程或明显重复再抽方法，超过 40 行评估拆分。注释解释约束。优先用 `if`，连续三元表达式不得超过 100 字符。
- 按对象集中赋值，先子后父，对象间空一行。保留权限判断、状态变更、回填 ID 的依赖顺序。
- 慢连接和阻塞 I/O 不进生产工作线程。异步、流式和连接相关改动须验证断线重连、超时、重试幂等、不可恢复失败、终态和资源释放。
- 工单数据导出每一步落地或调整时，在同一变更中同步更新[工单查询结果导出设计](docs/design/ticket-data-export.cn.md)的相关设计、实施进度和验证范围。

## 验收

- **Java** 格式化前后核对 diff，脚本会处理全部 Git 改动中的 Java 文件。IDEA 打开项目、索引完成并保存文件后，完整运行 [`./scripts/format_java.sh`](scripts/format_java.sh)，多版本用 `IDEA_BIN` 指定。沿用 IDEA 实际优化器，不用手工整理、其他工具或跳过步骤的参数替代。随后编译并运行相关模块测试，涉及公共模块、DAO、初始化、权限、SQL 执行或插件协议时扩大范围。
- **前端** 遵守 [frontend/AGENTS.md](frontend/AGENTS.md)。接口名用驼峰。改任何前端源码后必须运行 `cd package && ./all_build.sh web`。涉及用户可见行为、布局、路由、权限、表单、状态流或接口契约时，使用 [verify-clouddm](skills/verify-clouddm/SKILL.md) 复测受影响条目，并按 `$maintain-verification-skill` 同步更新 `skills/verify-clouddm/`。
- 上述格式化和构建必须退出码为 0。失败先修复重试，无法解决时报告阻塞，不得以既有问题为由判定完成。
- 仅在用户明确要求时新增测试类。禁止为测试扩大生产 API 或增加专用方法。前端与 Web 用例统一维护在 [skills/verify-clouddm](skills/verify-clouddm/SKILL.md)，数据源后端专项矩阵维护在 `tests/datasource/`。单次结果在回复中报告，不提交日志或临时报告。

## Java 与插件

- 遵守模块边界，新增插件在 [backend/settings.gradle](backend/settings.gradle) 注册。类和枚举各自独立成文件，禁止内部类。方法和字段显式声明最小可见性。
- Lombok 只加需要的注解。同时需要 getter、setter 且需至少三个 Lombok 注解时，用 `@Data` 合并其覆盖项，不给只读对象加 setter。Jakarta 校验注解使用默认消息。
- 插件执行异常用 `ThirdPartyApiException`，业务异常用国际化的 `ErrorMessageException`。禁用 `@SneakyThrows`。捕获异常时用 `@Slf4j` 和 `log.error(msg, e)` 保留简短上下文与堆栈，不吞异常。

## 数据库变更

- 历史 Flyway 迁移只读。在 [scripts](backend/clouddm-boot/boot-initialization/src/main/java/com/clougence/clouddm/init/component/scripts/) 新增迁移，提交前检查已有脚本无修改、删除或改名。

  ```bash
  git diff --exit-code --no-renames --diff-filter=MDT HEAD -- ':(glob)backend/**/init/component/scripts/V*__*.java'
  ```

- `collectScript()` 只放 DDL。依赖旧结构的订正放 `beforeMigrate`，依赖新结构的放 `afterMigrate`。唯一、非空等约束依赖回填时，在同一钩子内先订正再加约束，注释说明顺序。
- 简单订正用 `safeExecute`，参数化或逐行处理用 `PreparedStatement` 和 try-with-resources。按账号、业务类型、来源和状态限定范围，明确去重保留规则，保护自定义数据、在途实例和历史记录。在隔离库验证存量数据、幂等、影响范围和约束，禁止在共享开发库重跑迁移。
- 复杂业务计算留给 Java，SQL 只取必要数据。MyBatis XML 对照 [DmApprovalProcessMapper.xml](backend/clouddm-platform/cgdm-dao/src/main/resources/mybatis/mapper/DmApprovalProcessMapper.xml)。每层四空格，顶层块间空一行，字段映射各占一行。关键字和标准函数大写，主子句、条件、逻辑符和赋值分行，逗号置行尾，块内对齐运算符。动态标签单独成行，保留紧凑公共列，含尖括号的比较符用 `<![CDATA[ >= ]]>`。

## 数据源函数与鉴权

- 参照 [sql-postgres](backend/clouddm-plugins/clouddm-sql/sql-postgres/) 的 `*-built-in-functions.json` 和 `*-analysis-resources.json`，沿用紧凑排版。按目标产品的官方大版本资料登记并保留来源，区分产品版本和兼容内核。复用版本枚举的 `parse()` 与 `LATEST`，未知版本不得伪造或默认放行。
- 只在各方言的 `ResourceRegistry` 单例构造器加载资源，保留版本信息。拆句、行为分析和 `SysObjectRegistrySpi` 共用注册器，后者只鉴权。只改必要的 Visitor 逻辑，不能只补 JSON。
- 普通内置函数只豁免 `CALL`。表查询、特权或不安全操作以及访问的配置、文件仍须独立鉴权。回归覆盖版本边界、未知版本、普通与管理函数、自定义函数、限定名和引号。代码、资源和测试按数据源归组，公共改动单列。

## 评审与交付

只报告有依据且影响行为、维护或契约的问题，优先查状态一致性、权限绕过、升级兼容和资源泄漏。提交遵循 Conventional Commits，排除无关改动和临时产物。PR 写清改动、原因和验证结果。

@AGENTS.local.md
