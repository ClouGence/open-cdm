# Halo 数据源连接指南

本文介绍如何在 CloudDM 中连接 Halo 数据库，重点说明 JDBC 驱动的获取和放置位置。

## 一、说明

Halo 是国产数据库，兼容 PostgreSQL。它的 JDBC 驱动由数据库厂商提供，没有发布到 Maven 中央仓库，所以 CloudDM 安装包不自带这个驱动，也无法在线下载。

使用前需要先向 Halo 供应商获取驱动文件，手动放到 CloudDM 的驱动目录下，再到页面上完成一次驱动登记。

## 二、驱动信息

| 项目       | 内容                                         |
|----------|----------------------------------------------|
| 驱动家族     | `Halo JDBC Driver`                           |
| 驱动版本     | `1.8`                                        |
| 驱动文件     | `Halojdbc-1.8.jar`                           |
| 驱动类      | `com.halo.Driver`                            |
| URL 格式   | `jdbc:halo://<主机>:<端口>/<数据库>`               |
| 默认端口     | `1921`                                       |
| 默认数据库    | `halo0root`                                  |

## 三、驱动放置位置

驱动的相对位置是固定的：

```text
drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar
```

两级目录名分别是驱动家族和驱动版本，必须和上面的表格**完全一致**，`Halo JDBC Driver` 中间的空格不能省略。文件名也必须保持 `Halojdbc-1.8.jar`。

`drivers` 目录位于 CloudDM 的数据目录下，不同部署方式的完整路径如下：

| 部署方式                 | 完整路径                                                                 |
|----------------------|-----------------------------------------------------------------------|
| 安装包（单机模式）            | `<安装目录>/data/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar`              |
| Docker（单机模式）          | 容器内 `/root/cgdm/alone/data/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar` |
| Docker（单机模式，挂载宿主机目录）  | 宿主机 `<挂载目录>/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar`，例如挂载了 `/data/cgdm/data` 时是 `/data/cgdm/data/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar` |
| 安装包（集群模式）            | Console 节点的 `<安装目录>/data/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar`    |
| Docker（集群模式）          | Console 容器内 `/root/cgdm/console/data/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar` |

说明：

- **安装包部署**：`data` 目录和 `bin` 目录同级。
- **集群模式**：只需要把驱动放到 Console 节点。在页面上点击“下载”后，Console 会自动把驱动文件下发给各个 Sidecar 节点。

## 四、操作步骤

### 1. 获取驱动

向 Halo 供应商获取 `Halojdbc-1.8.jar`。如果拿到的文件名不同，上传前改回这个名字。

### 2. 上传驱动

在 CloudDM 所在服务器上创建目录并上传文件。路径包含空格，命令里需要加引号：

```bash
mkdir -p "<数据目录>/drivers/Halo JDBC Driver/1.8"

cp Halojdbc-1.8.jar "<数据目录>/drivers/Halo JDBC Driver/1.8/"
```

Docker 部署时可以直接拷进容器，或者拷到挂载的宿主机目录：

```bash
# 拷进容器
docker exec cgdm-alone mkdir -p "/root/cgdm/alone/data/drivers/Halo JDBC Driver/1.8"
docker cp Halojdbc-1.8.jar "cgdm-alone:/root/cgdm/alone/data/drivers/Halo JDBC Driver/1.8/"
```

上传后确认运行 CloudDM 的系统账号对该文件有读权限：

```bash
chmod 644 "<数据目录>/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar"
```

### 3. 在页面上登记驱动

1. 用管理员账号登录 CloudDM，进入 **数据源管理**，点击 **添加**。
2. 数据源类型选择 **Halo**。
3. 此时驱动一栏显示 **驱动未就绪**，旁边有 **下载** 按钮。
4. 点击 **下载**，等待状态变为就绪。

对 Halo 来说，“下载”不会访问网络，只会检查上一步放置的文件是否存在、是否可读，检查通过后登记这个驱动。

### 4. 填写连接信息并保存

| 配置项    | 说明                            |
|--------|-------------------------------|
| 主机     | Halo 数据库的地址                  |
| 端口     | 默认 `1921`，按实际环境填写           |
| 默认数据库   | 默认 `halo0root`，改成 Halo 上实际存在的库 |
| 默认 Schema | 按需填写，可以留空                  |
| 用户名、密码 | Halo 数据库的账号                    |

点击 **测试连接**，通过后保存。

## 五、常见问题

**点击“下载”后提示失败，日志里有 `path not found`**

驱动文件的位置或名称不对。对照第三节检查完整路径，重点确认目录名 `Halo JDBC Driver` 带空格、版本目录是 `1.8`、文件名是 `Halojdbc-1.8.jar`。修正后重新点击“下载”。

**日志里有 `path exists but cannot read`**

文件在，但运行 CloudDM 的系统账号没有读权限。执行第四节的 `chmod 644` 后重新点击“下载”。

**测试连接提示数据库不存在**

“默认数据库”填的库在 Halo 上不存在。把“默认数据库”改成实际存在的库。

**驱动状态一直未就绪**

先确认文件已放在**运行 CloudDM 的那台机器**的数据目录下，再点击“下载”或“检查”刷新状态。

**替换了驱动文件**

替换后需要重新点击一次“下载”，否则 CloudDM 仍按旧文件的状态判断。

**集群模式下部分节点未就绪**

确认驱动已放在 Console 节点，然后在页面上重新点击“下载”，由 Console 重新下发给 Sidecar。

## 六、自定义驱动目录

CloudDM 默认使用数据目录下的 `drivers`。如果启动参数里配置了 `-DdriverDirectory`，驱动目录以该参数为准：填写绝对路径时直接使用该路径，填写相对路径时相对数据目录。上述相对位置 `Halo JDBC Driver/1.8/Halojdbc-1.8.jar` 不变。
