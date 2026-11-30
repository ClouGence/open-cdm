#!/bin/bash
# ============================================================================
# build-offline-drivers.sh - Build the offline driver package (drivers.tar.gz)
#
# The package covers every drivers.xml of the plugin modules registered in the
# backend Gradle build, resolved with full maven transitive dependencies, in the
# exact layout the runtime driver directory expects. It is used for offline
# deployments, see https://www.cdmgr.com/docs/resource/offline_driver_loading
#
# Usage:
#   ./build-offline-drivers.sh            Resolve missing drivers and pack drivers.tar.gz
#
# Environment variables:
#   CG_DRIVER_MAVEN_REPOSITORY     Maven repository used for resolution
#                                  (default: https://repo1.maven.org/maven2).
#                                  Example: https://maven.aliyun.com/repository/public
#   CG_OFFLINE_DRIVER_THREADS      Parallel resolution threads (default: 6).
#   CG_OFFLINE_DRIVERS_BUNDLE_DIR  Override the resolved bundle cache directory
#                                  (default: package/pkg/builtin-drivers/offline-bundle).
#                                  Useful to share one cache across worktrees.
#
# Output:
#   package/build/drivers.tar.gz   Top-level directory inside the archive is drivers/.
#
# Notes:
#   - Re-runs are incremental: already resolved driver versions are skipped,
#     versions removed from plugin drivers.xml are pruned from the bundle.
#   - Drivers declared with file-type resources (e.g. GoldenDB) have no download
#     source and can never be part of the package; they are reported as manual.
#   - Known-unresolvable versions are listed with reasons in
#     package/pkg/builtin-drivers/offline-drivers-exclusions.txt.
#   - Coordinate changes affecting already released versions are listed in
#     package/pkg/builtin-drivers/offline-drivers-compatibility.txt; matching
#     versions carry both legacy and current resource ids in files.idx.
#   - The script does not upload anything. Publishing to the download bucket is
#     a separate manual step.
# ============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
BACKEND_DIR="$REPO_ROOT/backend"

if [ "${1:-}" = "-h" ] || [ "${1:-}" = "--help" ]; then
  sed -n '2,36p' "${BASH_SOURCE[0]}"
  exit 0
fi

echo "=== Resolving offline driver bundle (incremental) ==="
"$BACKEND_DIR/gradlew" -p "$BACKEND_DIR" -Ptarget=all :pkg-builtin-drivers:packageOfflineDrivers --console=plain

OUTPUT="$SCRIPT_DIR/build/drivers.tar.gz"
echo ""
if [ -f "$OUTPUT" ]; then
  echo "[DONE] offline driver package: $OUTPUT ($(du -h "$OUTPUT" | cut -f1 | tr -d ' '))"
  echo "next step: upload to the download bucket, then verify with:"
  echo "  tar -tzf $OUTPUT | head"
else
  echo "error: expected output not found: $OUTPUT" >&2
  exit 1
fi
