## Added

- Added optional AI SQL analysis for query and change tickets. It uses execution plans for query and change statements, table schemas, and security rule results to generate diagnoses ([PR #507](https://github.com/ClouGence/open-cdm/pull/507)).
- Added CloudDM OpenAPI V1 plugin support, with subaccount AK/SK signatures for datasource management, database and table metadata, data operations, and subaccount management ([PR #492](https://github.com/ClouGence/open-cdm/pull/492)).
- Added real-time SQL audit event delivery to Kafka through the audit export plugin, with retries on delivery failure and query result row counts on the SQL Audit page ([PR #500](https://github.com/ClouGence/open-cdm/pull/500)).
- Added active-active Console support for separate Console + Sidecar deployments and Control Cluster and Worker Clusters views in the Machine List. Fresh installations and upgrades require a stable, unique `clouddm.console.cluster.instance-id` for each Console instance ([PR #485](https://github.com/ClouGence/open-cdm/pull/485)).
- Added commercial plugin management for Console, including plugin uploads, version management, and synchronization across Control Cluster nodes ([PR #485](https://github.com/ClouGence/open-cdm/pull/485)).
- Added an environment column and filter to SQL audit logs. New entries record the environment at the time of SQL execution ([PR #494](https://github.com/ClouGence/open-cdm/pull/494)).
- Added a data editor to the SQL workspace for inserting, updating, and deleting records in tables and collections on supported datasources, with filtering, sorting, search, and query result export ([PR #491](https://github.com/ClouGence/open-cdm/pull/491)).
- Added SQL completion, syntax validation, and statement splitting for DB2, plus syntax validation for Dameng SQL ([PR #491](https://github.com/ClouGence/open-cdm/pull/491)).
- Added per-statement affected row counts to the automatic execution task list, contributed by community contributor [@congshenV](https://github.com/congshenV). Thank you for the contribution ([PR #481](https://github.com/ClouGence/open-cdm/pull/481)).
- Added subaccount resource handover. Administrators can transfer personal SQL scripts, release flows, and unfinished tickets to another subaccount under the same primary account. The system blocks deletion of subaccounts that still own these resources ([PR #499](https://github.com/ClouGence/open-cdm/pull/499)).
- Added resource scopes for custom roles so administrators can limit the environments, datasources, databases, and tables that subaccounts see when requesting permissions ([PR #506](https://github.com/ClouGence/open-cdm/pull/506)).
- Added a passwordless connection option for Redis and Valkey datasources ([PR #480](https://github.com/ClouGence/open-cdm/pull/480), [PR #514](https://github.com/ClouGence/open-cdm/pull/514)).
- Added an offline JDBC driver build workflow that produces `drivers.tar.gz` for offline deployments ([PR #496](https://github.com/ClouGence/open-cdm/pull/496)).

## Fixed

- Fixed MySQL SQL analysis failing to recognize `ALGORITHM` and `LOCK` clauses in `ALTER TABLE`, contributed by community contributor [@congshenV](https://github.com/congshenV). Thank you for the contribution ([PR #512](https://github.com/ClouGence/open-cdm/pull/512)).
- Fixed Excel exports failing when only some result columns were selected and duplicate column names causing exported values and cell comments to be misaligned ([PR #483](https://github.com/ClouGence/open-cdm/pull/483)).
- Fixed data editor pagination and row identification for Oracle and OceanBase Oracle mode, and metadata lookup for AnalyticDB MySQL, Dameng, and DB2 ([PR #491](https://github.com/ClouGence/open-cdm/pull/491)).
- Fixed OpenAPI data operations potentially returning before SQL session cleanup finished ([PR #491](https://github.com/ClouGence/open-cdm/pull/491)).
- Fixed ticket pre-analysis lease checks affected by application and database time zone differences, and execution plan analysis attempting rollbacks on datasources without transaction support ([PR #507](https://github.com/ClouGence/open-cdm/pull/507)).
- Fixed handler attribution for ticket analysis and system-run execution steps while preserving the actual operator on manual execution steps ([PR #499](https://github.com/ClouGence/open-cdm/pull/499)).
- Fixed dropdown options being clipped on the built-in approval flow configuration page, contributed by community contributor [@key9527](https://github.com/key9527). Thank you for the contribution ([PR #488](https://github.com/ClouGence/open-cdm/pull/488)).
- Fixed the Maven dependency coordinates for SQL Server JDBC 12.10.2, restoring online downloads and offline bundling ([PR #496](https://github.com/ClouGence/open-cdm/pull/496)). Fixed JDBC adapters with the same name potentially overwriting one another when multiple driver versions are loaded ([PR #514](https://github.com/ClouGence/open-cdm/pull/514)).
- Fixed Redis failing to list logical databases when the server does not provide the `CONFIG` command, and Valkey failing to restore the original logical database after probing ([PR #514](https://github.com/ClouGence/open-cdm/pull/514)).
