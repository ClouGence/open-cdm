# Halo Data Source Connection Guide

This guide explains how to connect CloudDM to a Halo database, with a focus on how to obtain the JDBC driver.

## 1. Overview

Halo is a database developed in China that is compatible with PostgreSQL. Its JDBC driver is published to Maven Central (`com.halodbtech:halo:1.0.16.1`). The CloudDM installation package does not ship it, but the web console can download it online.

In an online environment, click **Download**; in an offline environment, place the driver file manually in the CloudDM driver directory and then register it once from the web console.

## 2. Driver Information

| Item                 | Value                                           |
|----------------------|-------------------------------------------------|
| Driver family        | `Halo JDBC Driver`                              |
| Driver version       | `1.0.16.1`                                      |
| Maven coordinate     | `com.halodbtech:halo:1.0.16.1`                  |
| Driver file          | `halo-1.0.16.1.jar`                             |
| Driver class         | `com.halo.Driver`                               |
| URL format           | `jdbc:halo://<host>:<port>/<database>`           |
| Default port         | `1921`                                          |
| Default database     | `halo0root`                                     |

## 3. Obtaining the Driver

### Option 1: Online Download (Recommended)

On the add-data-source page for Halo, click **Download** in the driver section. CloudDM downloads the driver from the Maven repository and registers it automatically.

The default repository is `https://repo1.maven.org/maven2`. If the deployment environment cannot reach Maven Central, start CloudDM with `-Dcg.driver.maven.repository=<mirror URL>` to use another Maven repository.

### Option 2: Manual Placement (Offline)

The relative location of the driver is fixed:

```text
drivers/Halo JDBC Driver/1.0.16.1/halo-1.0.16.1.jar
```

The two directory levels are the driver family and the driver version. They must match the table above **exactly**, including the space in `Halo JDBC Driver`. The file name must also remain `halo-1.0.16.1.jar`.

The `drivers` directory sits under the CloudDM data directory. The full paths for each deployment method are listed below:

| Deployment method                        | Full path                                                                                      |
|------------------------------------------|------------------------------------------------------------------------------------------------|
| Install package (standalone mode)        | `<install directory>/data/drivers/Halo JDBC Driver/1.0.16.1/halo-1.0.16.1.jar`                   |
| Docker (standalone mode)                 | Inside the container: `/root/cgdm/alone/data/drivers/Halo JDBC Driver/1.0.16.1/halo-1.0.16.1.jar` |
| Docker (standalone mode, host mount)     | On the host: `<mount directory>/drivers/Halo JDBC Driver/1.0.16.1/halo-1.0.16.1.jar`             |
| Install package (cluster mode)           | On the Console node: `<install directory>/data/drivers/Halo JDBC Driver/1.0.16.1/halo-1.0.16.1.jar` |
| Docker (cluster mode)                    | Inside the Console container: `/root/cgdm/console/data/drivers/Halo JDBC Driver/1.0.16.1/halo-1.0.16.1.jar` |

Notes:

- **Install package deployment**: the `data` directory is a sibling of the `bin` directory.
- **Cluster mode**: place the driver on the Console node only. After you click **Download** in the web console, the Console automatically distributes the driver file to each Sidecar node.

## 4. Steps

### 4.1 Open the Add Data Source Page

Sign in to CloudDM with an administrator account, go to **Data Source Management**, click **Add**, and select **Halo** as the data source type.

### 4.2 Download the Driver

The driver section showing **Driver is not ready** is normal. Click **Download** next to it and wait until the status becomes ready.

Online environments download the driver directly. In offline environments, place the file as described in Option 2 first, then click **Download** to register it.

### 4.3 Enter Connection Details and Save

| Field                | Description                                                  |
|----------------------|--------------------------------------------------------------|
| Host                 | Address of the Halo database                                 |
| Port                 | `1921` by default. Change it to match your environment.       |
| Default Database     | `halo0root` by default. Change it to a database that exists on Halo. |
| Default Schema       | Optional. Leave it empty if not needed.                      |
| Username, Password   | Halo database account                                        |

Click **Test Connection**, then save after it succeeds.

## 5. FAQ

**Clicking Download fails**

First confirm that the deployment environment can reach `https://repo1.maven.org/maven2`, or use `-Dcg.driver.maven.repository` to point to a reachable mirror. For offline environments, place the driver file in the correct directory as described in Option 2, then click **Download** again.

**The log contains `path not found` (manual placement)**

The driver file is in the wrong location or has the wrong name. Check the full path against section 3. In particular, confirm that the directory name `Halo JDBC Driver` contains the space, the version directory is `1.0.16.1`, and the file name is `halo-1.0.16.1.jar`. Fix it and click **Download** again.

**The log contains `path exists but cannot read`**

The file exists, but the system account that runs CloudDM does not have read permission. Run `chmod 644` on the file and click **Download** again.

**Test Connection reports that the database does not exist**

The database entered in **Default Database** does not exist on Halo. Change it to a database that does.

**Some nodes are not ready in cluster mode**

Confirm that the driver has been placed on the Console node, then click **Download** in the web console again so that the Console redistributes it to the Sidecar nodes.

## 6. Custom Driver Directory

By default CloudDM uses the `drivers` directory under the data directory. If `-DdriverDirectory` is set in the startup parameters, that value is used instead: an absolute path is used as is, and a relative path is resolved against the data directory. The relative location `Halo JDBC Driver/1.0.16.1/halo-1.0.16.1.jar` does not change.
