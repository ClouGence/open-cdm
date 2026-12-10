# Silicon 内部本地运行指引

本文件仅用于内部 `origin` 仓库，不参与上游 `upstream` 同步。

## 本地端到端运行流程

### 前置工作

- 本地 MySQL：`127.0.0.1:3306/cdmgr`。
- Console 数据库配置位于 `backend/clouddm-boot/boot-console/src/main/resources/console.properties`。
- dmops 不做 migration，本地库中的 `ops_*` 表结构必须与当前代码保持一致。
- Sidecar 的 AK/SK/WSN 配置位于 `backend/clouddm-boot/boot-sidecar/src/main/resources/global_conf.properties`。
- dmops 的端口、数据库与身份密钥配置位于 `dmops/.env`。

### Console 与 dmops 配置校验

启动 dmops 前检查以下配置是否配对：

1. Console 配置：

   ```properties
   dmops.proxy.enabled=true
   dmops.proxy.base-url=http://127.0.0.1:18080
   dmops.proxy.identity.secret=<secret>
   ```

2. dmops 配置：

   ```properties
   DMOPS_PORT=18080
   DMOPS_IDENTITY_SECRET=<secret>
   ```

3. 校验规则：

   - `dmops.proxy.enabled` 必须为 `true`。
   - `dmops.proxy.base-url` 的端口必须等于 `DMOPS_PORT`。
   - `dmops.proxy.identity.secret` 必须与 `DMOPS_IDENTITY_SECRET` 完全一致。
   - 修改 Console 配置后重启 Console；修改 `dmops/.env` 后重启 dmops。

4. 页面验证：

   - Console 打开运维控制台，不应出现 `dmops is not configured`。
   - 未登录直接访问代理接口返回 `401 NotLogin` 属预期。

### 启动顺序

1. 启动 Console：

   ```bash
   cd backend
   ./gradlew :boot-console:run
   ```

   首次启动或存在待升级 migration 时会进入 INIT 模式；升级完成后进程会退出。再次执行同一命令进入 FULL 模式。验证地址：`http://localhost:8222`。

2. 启动 Sidecar：

   ```bash
   cd backend
   ./gradlew :boot-sidecar:run
   ```

   Sidecar 必须在 Console 后启动。验证日志中出现 `heartbeat success` 与 `ONLINE`。

3. 启动 dmops：

   ```bash
   cd dmops
   make run
   ```

   首次准备环境时执行：

   ```bash
   make venv PYTHON=python3.12
   make install
   ```

   dmops 本地默认端口为 `18080`。

## DmOps 功能开发自查

- 对外部 API 返回的枚举或业务类型值，确认列表展示、详情、注册、i18n、颜色映射都能识别；未识别值不能视为正常支持。
- 测试 fixture 中的代表性业务值必须被对应行为测试覆盖，不能只验证字段搬运。
- 复用已有表字段保存新语义时，先检查真实表类型、精度和单位，确认不会因类型截断或单位换算丢失信息。
- 修改同步范围、状态标记、删除或隐藏逻辑时，必须评估存量账号和存量资源的影响，特别是可能被标记为 Released、下线或隐藏的数据。
- 重构公共函数或对外接口前，先枚举原有可观察行为；保留的错误分支、降级和空态要么有测试，要么明确删除原因。
- 用新实现替换旧实现时直接修改原函数，不保留同名旧函数；Review Python 变更时检查重复定义、死代码和未使用 import。
- dmops 不做 migration，因此新增表、字段、索引或字段语义变更时，必须在 `dmops/README.md` 登记增量 DDL，并说明升级前后行为差异和存量数据回填策略。
- 云 API 或外部服务相关改动，测试和 Review 必须覆盖认证失败、瞬时失败、本地已有数据和空态兜底，不能只验证正常调用路径。
