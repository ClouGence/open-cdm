# Skills

This directory contains project-specific skills for maintaining open-cdm.

## Available Skills

| Skill | Purpose |
| --- | --- |
| [Open CDM Release Version](open-cdm-release-version/SKILL.md) (`open-cdm-release-version`) | Update a version and public references, generate bilingual release notes from commit messages, and credit verified community contributors. |
| [Open CDM Upgrade Version](open-cdm-upgrade-version/SKILL.md) (`open-cdm-upgrade-version`) | Upgrade and validate an Open-CDM test server over SSH with release verification, backups, health checks, and preserved rollback resources. |
| [Verify CloudDM](verify-clouddm/SKILL.md) (`verify-clouddm`) | Verify Web workflows, database connectivity, CRUD operations, and ticket execution in an isolated CloudDM instance. |

## Usage

Prepare a release with an explicit target version:

```text
$open-cdm-release-version 4.3.0
```

By default, a version update also prepares Chinese and English release notes and updates their index. Explicit requests for release notes only or version references only keep that narrower scope.

The release skill keeps commit, tag, branch, push, and PR operations outside the release-preparation workflow unless the user explicitly requests them.

Upgrade a test server by providing both the SSH username and host in the current request:

```text
$open-cdm-upgrade-version Upgrade Open-CDM to 4.3.0 on <ssh-user>@<ssh-host>.
```

The upgrade skill requires an explicit SSH target, verifies the selected release or successful CD run, and preserves backups and rollback resources. If no version is specified, it resolves the current stable release.

Run a verification from the repository root using the [verification guide](verify-clouddm/SKILL.md). Keep its feature map and Playwright scenarios synchronized with UI changes using `$maintain-verification-skill` and `skills/verify-clouddm/scripts/catalog`.

```text
$verify-clouddm Verify MySQL CRUD operations and ticket execution.
```

## Structure

Each skill keeps its entry instructions in `SKILL.md`. Optional `agents/`, `references/`, and `scripts/` directories provide UI metadata, focused guidance, and deterministic helpers used by that skill.

When updating a skill, keep links relative to its directory, avoid generated output and credentials, and validate any changed helper scripts before submitting the change.
