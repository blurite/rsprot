#!/usr/bin/env bash
# Install the fork for local server testing without overriding ~/.m2 artifacts.
set -euo pipefail
cd "$(dirname "$0")/.."
revision=${1:-243}
repository="$PWD/build/update-repository"
tasks=()
for module in buffer compression crypto haproxy protocol; do
    tasks+=(":${module}:publishToMavenLocal")
done
for module in common internal model desktop shared api; do
    tasks+=(":protocol:osrs-$revision:osrs-$revision-$module:publishToMavenLocal")
done
bash gradlew -PbundleUpdateNatives="${RSPROT_BUNDLE_NATIVES:-true}" -Dmaven.repo.local="$repository" "${tasks[@]}"
printf 'Local Maven repository %s\n' "$repository"
