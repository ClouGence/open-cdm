# Halo Data Source Connection Guide

This guide explains how to connect CloudDM to a Halo database, with a focus on how to obtain the JDBC driver and where to put it.

## 1. Overview

Halo is a database developed in China that is compatible with PostgreSQL. Its JDBC driver is provided by the database vendor and is not published to Maven Central, so the CloudDM installation package does not ship it and cannot download it online.

Before connecting, obtain the driver file from your Halo vendor, place it manually in the CloudDM driver directory, and register it once from the web console.

## 2. Driver Information

| Item                 | Value                                           |
|----------------------|-------------------------------------------------|
| Driver family        | `Halo JDBC Driver`                              |
| Driver version       | `1.8`                                           |
| Driver file          | `Halojdbc-1.8.jar`                              |
| Driver class         | `com.halo.Driver`                               |
| URL format           | `jdbc:halo://<host>:<port>/<database>`           |
| Default port         | `1921`                                          |
| Default database     | `halo0root`                                     |

## 3. Driver Location

The relative location of the driver is fixed:

```text
drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar
```

The two directory levels are the driver family and the driver version. They must match the table above **exactly**, including the space in `Halo JDBC Driver`. The file name must also remain `Halojdbc-1.8.jar`.

The `drivers` directory sits under the CloudDM data directory. The full paths for each deployment method are listed below:

| Deployment method                        | Full path                                                                                      |
|------------------------------------------|------------------------------------------------------------------------------------------------|
| Install package (standalone mode)        | `<install directory>/data/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar`                         |
| Docker (standalone mode)                 | Inside the container: `/root/cgdm/alone/data/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar`       |
| Docker (standalone mode, host mount)     | On the host: `<mount directory>/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar`. For example, if `/data/cgdm/data` is mounted, use `/data/cgdm/data/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar` |
| Install package (cluster mode)           | On the Console node: `<install directory>/data/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar`      |
| Docker (cluster mode)                    | Inside the Console container: `/root/cgdm/console/data/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar` |

Notes:

- **Install package deployment**: the `data` directory is a sibling of the `bin` directory.
- **Cluster mode**: place the driver on the Console node only. After you click **Download** in the web console, the Console automatically distributes the driver file to each Sidecar node.

## 4. Steps

### 4.1 Obtain the Driver

Obtain `Halojdbc-1.8.jar` from your Halo vendor. If the file you receive has a different name, rename it back before uploading.

### 4.2 Upload the Driver

Create the directory on the server that runs CloudDM and upload the file. The path contains a space, so quote it in commands:

```bash
mkdir -p "<data directory>/drivers/Halo JDBC Driver/1.8"

cp Halojdbc-1.8.jar "<data directory>/drivers/Halo JDBC Driver/1.8/"
```

For Docker deployments, copy the file into the container or into the mounted host directory:

```bash
# Copy into the container
docker exec cgdm-alone mkdir -p "/root/cgdm/alone/data/drivers/Halo JDBC Driver/1.8"
docker cp Halojdbc-1.8.jar "cgdm-alone:/root/cgdm/alone/data/drivers/Halo JDBC Driver/1.8/"
```

After uploading, make sure the system account that runs CloudDM can read the file:

```bash
chmod 644 "<data directory>/drivers/Halo JDBC Driver/1.8/Halojdbc-1.8.jar"
```

### 4.3 Register the Driver in the Web Console

1. Sign in to CloudDM with an administrator account, go to **Data Source Management**, and click **Add**.
2. Select **Halo** as the data source type.
3. The driver section shows **Driver is not ready** with a **Download** button next to it.
4. Click **Download** and wait until the status becomes ready.

For Halo, **Download** does not access the network. It only checks that the file placed in the previous step exists and is readable, and then registers the driver.

### 4.4 Enter Connection Details and Save

| Field                | Description                                                  |
|----------------------|--------------------------------------------------------------|
| Host                 | Address of the Halo database                                 |
| Port                 | `1921` by default. Change it to match your environment.       |
| Default Database     | `halo0root` by default. Change it to a database that exists on Halo. |
| Default Schema       | Optional. Leave it empty if not needed.                      |
| Username, Password   | Halo database account                                        |

Click **Test Connection**, then save after it succeeds.

## 5. FAQ

**Clicking Download fails and the log contains `path not found`**

The driver file is in the wrong location or has the wrong name. Check the full path against section 3. In particular, confirm that the directory name `Halo JDBC Driver` contains the space, the version directory is `1.8`, and the file name is `Halojdbc-1.8.jar`. Fix it and click **Download** again.

**The log contains `path exists but cannot read`**

The file exists, but the system account that runs CloudDM does not have read permission. Run the `chmod 644` command from section 4.2 and click **Download** again.

**Test Connection reports that the database does not exist**

The database entered in **Default Database** does not exist on Halo. Change it to a database that does.

**The driver status stays not ready**

Confirm that the file has been placed in the data directory **on the machine that runs CloudDM**, then click **Download** or **Check** to refresh the status.

**The driver file has been replaced**

Click **Download** again after replacing it. Otherwise CloudDM still judges the driver by the state of the old file.

**Some nodes are not ready in cluster mode**

Confirm that the driver has been placed on the Console node, then click **Download** in the web console again so that the Console redistributes it to the Sidecar nodes.

## 6. Custom Driver Directory

By default CloudDM uses the `drivers` directory under the data directory. If `-DdriverDirectory` is set in the startup parameters, that value is used instead: an absolute path is used as is, and a relative path is resolved against the data directory. The relative location `Halo JDBC Driver/1.8/Halojdbc-1.8.jar` does not change.
