# 内置驱动与离线驱动包

本模块包含两套相关但用途不同的驱动构建流程：

| 流程                                               | 输入                               | 用途                                                    |
|----------------------------------------------------|------------------------------------|---------------------------------------------------------|
| `generateBuiltinDrivers`                           | `built-in-drivers.xml`             | 构建随发行包内置的少量驱动，嵌入 tgz 和 Docker 镜像     |
| `generateOfflineDrivers` / `packageOfflineDrivers` | 所有已注册插件模块的 `drivers.xml` | 构建完整离线驱动包 `drivers.tar.gz`，供离线环境手工安装 |

离线包不会嵌入发行包（tgz / Docker 镜像），也不会自动上传 OSS 或下载站点；除手动按需构建外，CD 发版工作流也会自动构建并将其作为 `drivers.tar.gz` 上传到 GitHub Release。

## 构建离线包

在仓库根目录执行：

```bash
./package/build-offline-drivers.sh
```

输出文件：

```text
package/build/drivers.tar.gz
```

压缩包顶层目录为 `drivers/`，内部布局与运行时驱动目录一致：

```text
drivers/<driverFamily>/<version>/
├── files.idx
└── *.jar
```

安装方式见用户文档：<https://www.cdmgr.com/docs/resource/offline_driver_loading>

## 驱动来源与收录规则

离线包不维护独立的驱动清单。构建器扫描当前 Gradle build 中所有已注册模块的：

```text
src/main/resources/META-INF/clougence/drivers.xml
```

并使用运行时同一个 `DefaultDriverLoader` 加载、合并 family/version/resource。因此：

- 新增或删除插件模块后，离线包内容自动跟随；
- 在 `backend/settings.gradle` 中被注释的模块不会进入离线包，例如当前的 `ds-redshift`；
- 同一 family/version 被多个插件声明时，合并语义与运行时一致；
- `files.idx` 的 resource id 按完整 `resourceType + coordinate` 计算，和运行时严格一致；
- family 名中的 `/`、`\` 在磁盘目录名中会按运行时规则转为空格，例如 `MySQL Connector/J` 对应目录 `MySQL Connector J`。

`file` 类型资源没有远程下载源，不会进入离线包，只能由用户手工安装；当前 GoldenDB 属于这种情况。

## 增量缓存与可配置项

默认解析缓存在：

```text
package/pkg/builtin-drivers/offline-bundle/
```

该目录有意放在 `build/` 外，避免 `clean` 或重新打包时被删除。可以用环境变量共享缓存：

```bash
CG_OFFLINE_DRIVERS_BUNDLE_DIR=/path/to/offline-bundle ./package/build-offline-drivers.sh
```

其他配置：

| 环境变量                        | 默认值                           | 说明                                       |
|---------------------------------|----------------------------------|--------------------------------------------|
| `CG_DRIVER_MAVEN_REPOSITORY`    | `https://repo1.maven.org/maven2` | Maven 下载仓库；这是替换而不是追加仓库     |
| `CG_OFFLINE_DRIVER_THREADS`     | `6`                              | 并行解析版本数；GitHub Action 默认传入 `8` |
| `CG_OFFLINE_DRIVERS_BUNDLE_DIR` | 模块下 `offline-bundle/`         | 离线包缓存目录                             |

每次运行都会重新校验所有版本的索引完整性，而不是按整包哈希盲目跳过：

- 已完整解析的版本会被跳过；
- 任一文件缺失的版本会从空目录重建，避免旧坐标或旧依赖残留；
- 已从 `drivers.xml` 删除或显式排除的版本目录会被清理；
- `.maven-analysis` 是解析临时目录，不会进入最终压缩包。

## 不可解析版本排除清单

文件：

```text
package/pkg/builtin-drivers/offline-drivers-exclusions.txt
```

每行格式：

```text
<driverFamily>/<version>
```

只用于**上游构件本身不可解析**的情况，并必须在注释中说明原因。例如 `jTDS/1.2.8` 依赖的 `jcifs:1.3.12` 从未发布到 Maven
Central。排除项不会进入离线包，但会在构建日志中明确列出。

坐标写错时应优先修正对应插件的 `drivers.xml`，不要把可修复错误加入排除清单。上游问题修复或版本从插件中删除后，应同步移除排除项。

## 已发行版本坐标兼容

文件：

```text
package/pkg/builtin-drivers/offline-drivers-compatibility.txt
```

每行格式：

```text
<driverFamily>/<version>|<legacy maven coordinate>|<current maven coordinate>
```

离线包会被多个已发行产品版本共用，而运行时按发行版 `drivers.xml` 中的**完整坐标**计算 resource
id。若某个坐标在后续版本中被修正，旧发行版仍会查找旧坐标 id；仅修正新代码并不能让旧发行版识别离线包。

兼容条目会把当前坐标对应的索引行复制一份到 legacy 坐标 id，两组 id 指向同一批 jar：

- 新发行版读取 current id；
- 旧发行版读取 legacy id；
- 另一组 id 会被运行时忽略，不影响加载。

当前例子是 SQL Server `12.10.2`：v4.7.0 / v4.8.0 使用无 classifier 的 `com.microsoft.sqlserver:mssql-jdbc:12.10.2`，但
Maven Central 不存在这个无 classifier 构件；当前项目使用可解析的 `.jre8` 坐标。兼容索引使单独替换离线包也能覆盖这两个发行版的离线加载。

规则：

- 只有影响已发行版本时才添加兼容条目，并注明受影响版本；
- current 坐标必须仍是当前插件 `drivers.xml` 中可解析的坐标；
- legacy 坐标若重新被当前 `drivers.xml` 直接声明，兼容条目应移除；
- 不再支持相关旧发行版时才删除条目；
- 不要手工编辑 `files.idx`，必须通过该清单生成。

## GitHub Action

工作流：

```text
.github/workflows/offline-drivers.yml
```

支持两种触发方式：

- 手动触发：`Actions → Offline drivers → Run workflow`。
- 发版自动触发：`.github/workflows/cd.yml` 在 `build-tgz` 完成后通过 `workflow_call` 调用本工作流，并将产出的 `drivers.tar.gz` 自动上传为 GitHub Release 资产。

输入参数：

| 参数               | 默认值                           | 说明                       |
|--------------------|----------------------------------|----------------------------|
| `maven_repository` | `https://repo1.maven.org/maven2` | Maven 解析仓库，可换成镜像 |
| `threads`          | `8`                              | 并行解析线程数             |

产物是 GitHub Actions artifact：

```text
offline-drivers
├── drivers.tar.gz
├── drivers-file-list.txt
└── drivers-validation.txt
```

本工作流做基础结构校验并产出 workflow artifact；通过 CD 发版触发时，`drivers.tar.gz` 会自动上传到对应的 GitHub Release，但不会上传 OSS 或下载桶，发布下载站点仍是单独的人工步骤。

## 构建后检查

基础检查：

```bash
tar -tzf package/build/drivers.tar.gz | head
tar -tzf package/build/drivers.tar.gz | grep -c '/files\.idx$'
```

发布前应确认：

- 所有路径都位于顶层 `drivers/` 下；
- 不存在 `.maven-analysis`、`.DS_Store` 或构建哈希缓存文件；
- 每个 `files.idx` 引用的文件都存在且非空；
- 没有未被任何 `files.idx` 引用的孤儿 jar；
- family/version 集合与当前已注册插件的 `drivers.xml` 一致；
- 对已发行版本做过坐标修正时，兼容清单和双索引都已覆盖。

## 维护流程

1. 修改插件 `drivers.xml` 或驱动构建配置。
2. 执行 `./package/build-offline-drivers.sh`。
3. 检查构建日志中的 `manual-only`、`excluded`、`failed` 和 `compatibility aliases`。
4. 检查 `drivers.tar.gz` 结构和索引引用。
5. 下载并核对 Action artifact，或直接使用本地构建结果，再手工发布到下载桶。
6. 若是坐标修正，评估是否需要维护 `offline-drivers-compatibility.txt`；若是上游构件不存在，评估是否需要维护
   `offline-drivers-exclusions.txt`。
