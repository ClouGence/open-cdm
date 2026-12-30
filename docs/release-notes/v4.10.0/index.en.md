## Added

- Added data imports through SQL tickets. Map CSV, JSON, or XLSX fields to columns in a target table, or upload a SQL script directly. Reviewers can preview the SQL before execution ([PR #547](https://github.com/ClouGence/open-cdm/pull/547)).
- Added data exports through SQL tickets. Applicants can export results from one or more read-only queries as CSV, JSON, XLSX, or SQL files, track progress per statement, and download the results ([PR #529](https://github.com/ClouGence/open-cdm/pull/529)).
- Added rollback backups for SQL tickets. With the data rollback plugin enabled, you can generate rollback SQL after a transaction commits, set backup retention, and create rollback tickets from backups ([PR #537](https://github.com/ClouGence/open-cdm/pull/537)).
- Added role-based filtering of the datasources, databases, and schemas available to subaccounts when creating SQL tickets ([PR #541](https://github.com/ClouGence/open-cdm/pull/541)).
- Added SQL audit reports with hourly and daily trends for active users, SQL executions, change statements, and query result rows, plus the 10 instances with the most SQL executions ([PR #533](https://github.com/ClouGence/open-cdm/pull/533)).
- Added an MCP gateway to the OpenAPI plugin, with separate switches for OpenAPI and MCP, per-subaccount MCP tokens, and request source filters in SQL audit logs ([PR #534](https://github.com/ClouGence/open-cdm/pull/534)).
- Added a Data Query action that copies the instance ID, description, and address as JSON for use with MCP tools ([PR #534](https://github.com/ClouGence/open-cdm/pull/534)).
- Added OpenAPI V1 endpoints to list roles and permission labels, create, update, and delete custom roles, and configure role resource scopes ([PR #542](https://github.com/ClouGence/open-cdm/pull/542)).
- Added Sidecar commercial plugin management. In Deployment Management, you can assign plugin versions to individual Console and Sidecar nodes, check synchronization status, and restart nodes ([PR #525](https://github.com/ClouGence/open-cdm/pull/525)).
- Added worker node monitoring for system load, CPU usage, JVM memory, and session counts ([PR #525](https://github.com/ClouGence/open-cdm/pull/525)).
- Added support for nested `find` queries in MongoDB filters, including sorting, limiting, and mapping results for use in conditions such as `$in`, contributed by community contributor [@48N6E](https://github.com/48N6E)—thank you! ([PR #451](https://github.com/ClouGence/open-cdm/pull/451)).
- Added support for downloading the official Halo JDBC driver `1.0.16.1` directly in CloudDM, contributed by community contributor [@WJX20](https://github.com/WJX20)—thank you! ([PR #540](https://github.com/ClouGence/open-cdm/pull/540)).
- Added a SQL plugin API that lets MySQL analyze scripts without splitting each statement a second time, contributed by community contributor [@Ciastekbatak](https://github.com/Ciastekbatak)—thank you! ([PR #536](https://github.com/ClouGence/open-cdm/pull/536)).

## Fixed

- Fixed an issue where clicking Confirm in the Data Query ticket dialog neither submitted the ticket nor displayed a message ([PR #523](https://github.com/ClouGence/open-cdm/pull/523)).
- Fixed an issue that let subaccounts terminate, retry, or skip ticket execution tasks without the required permissions ([PR #529](https://github.com/ClouGence/open-cdm/pull/529)).
- Fixed a security rule that incorrectly flagged `UPDATE` and `DELETE` statements as missing a condition when a `WHERE` clause referenced a column inside a function, contributed by community contributor [@SanzarRehman](https://github.com/SanzarRehman)—thank you! ([PR #530](https://github.com/ClouGence/open-cdm/pull/530)).
- Fixed column lookup failures on case-insensitive MySQL servers when the table name in a query differed in case from the stored name, contributed by community contributor [@therajchhetri](https://github.com/therajchhetri)—thank you! ([PR #539](https://github.com/ClouGence/open-cdm/pull/539)).
- Fixed an issue on case-sensitive MySQL servers where index and constraint metadata could be mixed up for database or table names that differed only in case ([PR #537](https://github.com/ClouGence/open-cdm/pull/537)).
- Fixed an issue that prevented changing the auto-commit setting for PolarDB MySQL ([PR #547](https://github.com/ClouGence/open-cdm/pull/547)).
- Fixed an issue where deleting one Feishu approval template marked valid templates in other environments as deleted and prevented the list from refreshing, contributed by community contributor [@fengruiwd](https://github.com/fengruiwd)—thank you! ([PR #527](https://github.com/ClouGence/open-cdm/pull/527)).
- Fixed compatibility with legacy WeCom approval templates that reserve a field for rollback SQL before the affected row count ([PR #537](https://github.com/ClouGence/open-cdm/pull/537)).
- Fixed an issue where the Console still displayed the old name after a custom role was renamed ([PR #542](https://github.com/ClouGence/open-cdm/pull/542)).
- Fixed an issue where retrying a successful OpenAPI datasource deletion with the same idempotency key failed to return the original result ([PR #542](https://github.com/ClouGence/open-cdm/pull/542)).
- Fixed SQL workspace context menus appearing behind scrollbars or panel dividers ([PR #534](https://github.com/ClouGence/open-cdm/pull/534)).
- Fixed stale editor scrollbars that remained visible after returning to the SQL workspace ([PR #525](https://github.com/ClouGence/open-cdm/pull/525)).
