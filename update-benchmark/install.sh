#!/usr/bin/env bash
# Publish into an isolated repository for local servers and parity checks.
set -euo pipefail
cd "$(dirname "$0")/.."
repository="$PWD/build/update-repository"
tasks=()
for module in buffer compression crypto haproxy protocol; do
    tasks+=(":${module}:publishToMavenLocal")
done

if [[ ${1:-} == --parity ]]; then
    # Only revisions with a resident encoder can exercise the native scene.
    revisions=()
    for model in protocol/osrs-*/osrs-*-model; do
        if [[ -f "$model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/ResidentUpdates.kt" ]]; then
            revision=${model##*/osrs-}
            revisions+=("${revision%-model}")
        fi
    done
    if (( ${#revisions[@]} == 0 )); then
        echo 'No resident desktop revisions found' >&2
        exit 1
    fi
else
    revisions=("${1:-243}")
fi
for revision in "${revisions[@]}"; do
    for module in common internal model desktop shared api; do
        tasks+=(":protocol:osrs-$revision:osrs-$revision-$module:publishToMavenLocal")
    done
done
bash gradlew -PbundleUpdateNatives="${RSPROT_BUNDLE_NATIVES:-true}" -Dmaven.repo.local="$repository" "${tasks[@]}"
printf '%s\n' "${revisions[@]}" > "$repository/revisions.txt"
printf 'Local Maven repository %s\n' "$repository"
