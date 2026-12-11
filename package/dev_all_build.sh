#!/bin/bash

set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../backend"

./gradlew -Pprofile=dev -Ptarget=none -PbuildFrontend=true buildx local -x test --parallel --max-workers=6
./gradlew -PbuildFrontend=true publishToMavenLocal --parallel --max-workers=6
