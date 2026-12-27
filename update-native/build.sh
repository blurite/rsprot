#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JAVA_HOME:?Set JAVA_HOME to the JDK directory}"
mkdir -p build
flags=(-std=c++17 -O3 -Wall -Wextra -Wno-missing-field-initializers -fPIC -shared
       "-I$JAVA_HOME/include" "-I$JAVA_HOME/include/linux" -Ibuild)
libs=()
if [[ "${1:-}" != "--simd-only" ]]; then
    glslangValidator -V pack.comp --vn packCode -o build/pack.h
    compile() {
        local code="$1" source="$2"
        shift 2
        glslangValidator --target-env vulkan1.1 -V -DRESIDENT "$@" "resident/$source.comp" --vn "${code}Code" -o "build/$code.h"
    }
    compile clear clear
    compile changePlayers changes -DPLAYER
    compile changeNpcs changes
    compile zones zones
    compile players players
    compile npcs npcs
    compile warpPlayers players -DISPC_FULL32 -DISPC_GROUP_SIZE=256 -DSKIP_EMPTY
    compile warpNpcs npcs -DISPC_FULL32
    flags+=(-DWITH_VULKAN)
    libs+=(-lvulkan)
fi
"${CXX:-c++}" "${flags[@]}" updates.cpp "${libs[@]}" -o build/librsprot_updates.so
