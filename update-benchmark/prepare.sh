#!/usr/bin/env bash
# Compile the same black-box driver against the upstream tree and the current checkout.
set -euo pipefail
cd "$(dirname "$0")/.."
root="$PWD"
out="$root/build/update-benchmark"
mkdir -p "$out"
baseline="$(mktemp -d "$out/stock.XXXXXXXX")"
git archive accd0e79f8cc1970fc0e886233563d0e665c87a5 | tar -x -C "$baseline"
compile_driver() {
    local tree="$1" label="$2"
    (
        cd "$tree"
        bash gradlew --max-workers=4 \
            -I "$root/update-benchmark/benchmark.gradle" \
            -Ddriver="$root/update-benchmark" -Doutput="$out/$label.cp" \
            :protocol:osrs-243:osrs-243-desktop:updateClasspath
    )
}
compile_driver "$baseline" stock
compile_driver "$root" current
printf 'Ready to run python3 update-benchmark/run.py %s\n' "$out"
