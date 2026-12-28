# RSProt benchmarks

**Revision 243 desktop · 2,000 players · 10,000 NPCs**

Each measurement covers one complete game tick of player and NPC updates across all viewers. It includes actor changes, world entities, visibility, encoding, retrieving packets and releasing buffers. Gameplay logic, sockets, encryption and hashing are outside the timer.

[Workloads](#workloads) · [How updating works](#how-updating-works) · [Maven setup](#using-the-fork) · [Byte parity](#packaged-jar-parity) · [Reproduce](#reproduce-the-results)

## Update time

Each cell shows **median / p95 in milliseconds**. Speedup divides the stock median by the backend median with the same worker count. All timed SIMD and GPU ticks encoded both player and NPC packets on the selected backend.

Linux x64 · Ryzen 9 5900X · GeForce RTX 3080 · Corretto 21.0.13.1 · [stock `accd0e79`](https://github.com/JayArrowz/rsprot/commit/accd0e79f8cc1970fc0e886233563d0e665c87a5) · [measured build `1bca645e`](https://github.com/JayArrowz/rsprot/commit/1bca645ecd7d2ffa7fe89dcc31ab5fa076303db0)

### Single thread

| Workload | Stock RSProt | Kotlin | SIMD (AVX2) | GPU (Vulkan) |
|---|---:|---:|---:|---:|
| Full | 119.243 / 122.208 | 10.800 / 11.925 · 11.04× | 6.146 / 6.467 · 19.40× | **2.587 / 3.426** · 46.09× |
| Mixed | 86.953 / 89.299 | 2.621 / 3.229 · 33.18× | 2.450 / 2.850 · 35.49× | **1.660 / 2.300** · 52.39× |
| Churn | 112.670 / 116.891 | 38.444 / 40.061 · 2.93× | 9.979 / 10.415 · 11.29× | **3.263 / 3.991** · 34.53× |

### Four CPU workers

The GPU uses one calling thread. Its results appear only in the single-thread table.

| Workload | Stock RSProt | Kotlin | SIMD (AVX2) |
|---|---:|---:|---:|
| Full | 49.478 / 52.393 | 10.256 / 13.063 · 4.82× | **5.013 / 6.242** · 9.87× |
| Mixed | 32.341 / 37.380 | 3.381 / 8.642 · 9.57× | **2.125 / 3.641** · 15.22× |
| Churn | 46.582 / 52.932 | 14.659 / 17.176 · 3.18× | **6.974 / 8.320** · 6.68× |

### Speedup over stock

Each block represents about 1×. The stock baseline uses the worker count (N) shown on each row.

```text
Case    Mode    N  Speedup
Full    Kotlin  1  11.04×  ███████████
Full    SIMD    1  19.40×  ███████████████████
Full    GPU     1  46.09×  ██████████████████████████████████████████████
Mixed   Kotlin  1  33.18×  █████████████████████████████████
Mixed   SIMD    1  35.49×  ███████████████████████████████████
Mixed   GPU     1  52.39×  ████████████████████████████████████████████████████
Churn   Kotlin  1   2.93×  ███
Churn   SIMD    1  11.29×  ███████████
Churn   GPU     1  34.53×  ███████████████████████████████████

Full    Kotlin  4   4.82×  █████
Full    SIMD    4   9.87×  ██████████
Mixed   Kotlin  4   9.57×  ██████████
Mixed   SIMD    4  15.22×  ███████████████
Churn   Kotlin  4   3.18×  ███
Churn   SIMD    4   6.68×  ███████
```

[Timing summary](update-benchmark/timings.csv) · [Raw samples](update-benchmark/samples.csv) · [Packet digests and backend counters](update-benchmark/parity.csv)

## Live OpenRune GPU profile

A separate local revision 243 run used 2,000 scripted TCP clients and one interactive player on an RTX 3080. The scripted clients authenticated, walked, chatted and read framed packets. They skipped payload decoding. The test server used a higher loopback connection limit and dedicated test login workers. OpenRune also maintains headless protocol views. Separate snapshots after the sample found 2,011 total viewer slots and about 26,000 allocated NPCs across the world.

After ten settling ticks, **100 of 100 cycles used joint GPU updates**, including all 44 cycles with NPC population changes. The server recorded 38 allocations and 37 releases. Occupancy peaked at 15,212 zones. Player logins during the ramp still caused fallback and are outside this window.

| Live measurement | Median ms | p95 ms |
|---|---:|---:|
| Game cycle including RSProt | 83.340 | 93.449 |
| RSProt update call | 10.344 | 15.059 |
| Player work | 4.336 | 6.515 |
| NPC work | 4.800 | 7.247 |
| Shared work | 1.037 | 2.087 |
| GPU player dispatch alone | 0.715 | 2.664 |
| GPU NPC dispatch alone | 0.749 | 2.815 |

The live timer covers `InfoProtocols.update()`. [Profiling](#profiling-the-update) includes host work and waits. The GPU dispatches are subsets of player and NPC work. Each percentile is computed independently. These timings include profiling overhead and exclude packet retrieval and socket writes from the RSProt call.

## Workloads

| Timed scenario | What happens each tick |
|---|---|
| **Full** | Seven groups of 256 players put 255 neighbours around each viewer. The remaining 208 players cover 73 smaller rooms. Each room has 125 NPCs. Every actor moves and speaks. A quarter of players change colour, half change sequence and an eighth receive a hit. |
| **Mixed** | 125 groups of 16 players and 80 NPCs. Half of each population walks and an eighth speaks. |
| **Churn** | 80 groups start with 25 players and 125 NPCs. Players switch rooms, planes, coarse regions and hidden state. NPCs walk or teleport across zones. Up to 157 NPCs compete for 149 slots. Actors also change appearance, take hits, speak and animate. |

Six additional cases check correctness. Each replay covers eight ticks. The zones case runs in the parity suite. The counts below show where SIMD and Vulkan performed the update. Kotlin handles the remaining work.

| Case | Behaviour under test | Joint ticks | Player-only ticks |
|---|---|---:|---:|
| Transition | Appearance, tint, hiding, NPC despawn, respawn, index reuse and same-zone re-entry | 8 | 0 |
| Zones | Transition plus 15,964 remote NPCs in separate zones. A quarter move to new zones per tick | 8 | 0 |
| Dynamic | Login, logout, reconnect, instances, custom callbacks, high IDs, equipment and extended masks | 0 | 6 |
| Visibility | Per-viewer exclusions, specific visibility, chat, spot animations, headbars and NPC customisation | 8 | 0 |
| Resize | Groups of 400, adaptive view range, priority overrides and room changes | 8 | 0 |
| Packed | Seven groups of 256 and one of 208, with movement and mask changes | 8 | 0 |

## How updating works

Kotlin owns the protocol state and the revision-specific codecs. In resident mode the selected backend keeps actor data and ordered visibility lists between ticks. Kotlin sends changed records and imports the complete history when necessary.

| Stage | Optimisation |
|---|---|
| Candidate selection | [Player bitsets](protocol/src/main/kotlin/net/rsprot/protocol/update/PlayerCandidates.kt) group indices into 32-tile cells. [NPC membership](protocol/src/main/kotlin/net/rsprot/protocol/update/NpcMembership.kt) uses generation counters to distinguish retained and reused indices. The selector preserves priority and insertion order. |
| Masks and packets | Writers cache reusable mask bytes per actor. [Stable groups](protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/StablePackets.kt) can share complete packets when visibility, order and observer state agree. Personal changes get distinct rows. |
| CPU and SIMD | [Field writers](protocol/src/main/kotlin/net/rsprot/protocol/update/UpdateBatch.kt) accumulate bits before writing words. [SIMD](update-native/simd_scene.h) compares several coordinates at once and aligns fields before merging shared words in order. [Workers](protocol/src/main/kotlin/net/rsprot/protocol/update/UpdateJobs.kt) split observer rows into batches. |
| GPU | [One Vulkan submission](update-native/resident.h) applies changes, updates zones, selects actors and assembles both packet streams. The JVM waits on one fence, validates the frames and publishes Netty views. Change masks identify which observer lists need copying back. |

The backend selector and shared bit writers cover revisions 221–243. Joint batching starts at 235, the player candidate index at 237 and NPC generation tracking at 239. Resident selection, shared complete packets and mapped output target revision 243 desktop. See the [resident layout and mask guide](update-native/resident/README.md).

### Protocol compatibility

- `residentDesktop` declares that a writer or NPC resolution encoder implements the revision 243 desktop layout. Custom codecs default to regular encoding. `desktopColourOffset` locates the five colour bytes in a cached appearance so colour-only edits can update them in place. Other appearance changes invalidate the offset. Both properties stay inside RSProt. Neither adds a wire field or requires OpenRune.
- The native encoder accepts desktop mask variants from the existing writers. Personal tints, source-specific colours, capture side effects, oversized masks and unsupported custom codecs can require regular encoding. New masks can use the Kotlin writer immediately.
- Specific visibility and [per-viewer NPC exclusions](protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/npcinfo/NpcVisibilityFilter.kt) can stay resident. Clear exclusions before reusing indices. For arbitrary filter callbacks or active world entities, Kotlin handles NPC selection and per-world packets. Eligible players stay on the selected backend.
- Joint residency requires at least 64 desktop viewers in the root world, standard NPC priorities and capacity, a three-zone search radius and at most one private player priority override per viewer. Player membership uses a bitmap for up to 2,047 slots. The GPU can stage 1,280 player masks per viewer. NPC rows allow 149 members and 1,024 scanned candidates. Packets are limited to 29,000 bytes. An oversized frame is rejected before publication. NPC spawns, despawns and index reuse update the resident scene. Player login and reconnect can interrupt residency. The next eligible tick imports authoritative history.
- Both native backends can return read-only Netty views. Retain and release them normally. Holding both output frames forces regular encoding until one is free. Never keep raw pointers after release.

<details>
<summary>Memory and encoding limits</summary>

Vulkan requests 160.0 MiB of device-local and 422.3 MiB of host-visible buffers. Actual placement depends on the driver. SIMD reserves about 64.5 MiB for actors and history, plus zone storage and a 64 KiB reverse map per worker. Each of its two output pairs reserves 158.6 MiB of virtual address space. Each resident protocol uses a 16 MiB input buffer and a 17.17 MiB history import buffer.

The GPU index has 32,768 slots for occupied zones and allows 256 occupants per zone. Empty zones release their slots. During movement both old and incoming zones can occupy slots until the zone pass runs. If a key cannot be placed within 64 probes or a zone overflows, the tick uses regular encoding. Cached appearances allow 144 encoded bytes. Writer variants allow 255 bytes per player mask and 112 per NPC mask.

</details>

## Using the fork

Choose the backend at JVM startup. Keep the existing `infoProtocols.update()` calls. Install matching RSProt modules together and recompile custom NPC resolution encoders against the updated interface. `UpdateBackend.implementation` reports the selected kernel or GPU. Missing native support or an unsupported device fails initialization.

| JVM option | Runtime |
|---|---|
| `-Dnet.rsprot.updateBackend=cpu` | Default Kotlin path with no native dependency |
| `-Dnet.rsprot.updateBackend=simd` | Native CPU dispatch with the existing RSProt worker configuration |
| `-Dnet.rsprot.updateBackend=gpu` | One calling thread and one Vulkan compute queue |

### Platforms and GPU lanes

| JVM platform | CPU SIMD | GPU runtime |
|---|---|---|
| Windows x64 | SSE2, AVX2 or AVX-512 | System `vulkan-1.dll` and vendor driver |
| Linux x64 / ARM64, glibc 2.28+ | SSE2, AVX2 or AVX-512 / NEON | System `libvulkan.so.1` and vendor driver |
| macOS 12+ Intel / Apple Silicon | SSE2, AVX2 or AVX-512 / NEON | Bundled [MoltenVK](https://github.com/KhronosGroup/MoltenVK/blob/main/Docs/MoltenVK_Runtime_UserGuide.md) over Metal |

The x64 runtime checks CPU features and OS vector register support. The field writer can use AVX-512F and the rectangle comparison can use AVX-512BW. ARM64 uses NEON. Kotlin and SIMD never load Vulkan.

**GPU subgroup width varies.** Only the NVIDIA fast path requires 32-lane subgroups, compute arithmetic, relative shuffle and ballot. It uses 256 invocations per player workgroup and 128 for NPCs. Portable shaders use 128 invocations with shared memory and barriers, regardless of subgroup width. Set `RSPROT_PORTABLE=1` to force them. Both paths require Vulkan 1.1 compute, 32 KiB of shared memory per workgroup and enough space for the scene buffers.

### Building the Maven repository

Unpack **rsprot-maven** from the [Actions workflow](.github/workflows/update-parity.yml) or run the commands below on Linux with JDK 21 on PATH and in `JAVA_HOME`, the Gradle JDK 11 toolchain, Python 3.12, `glslangValidator` and `spirv-val`.

```bash
python3 -m pip install ziglang==0.14.1
bash update-benchmark/install.sh
```

Point the server's Maven repository at the directory containing `net/` (`build/update-repository` for local builds). Resolve all `net.rsprot` modules there. The desktop dependency pulls in `net.rsprot:protocol` with all five native libraries, both MoltenVK builds and license notices. [The loader](protocol/src/main/kotlin/net/rsprot/protocol/update/NativeUpdateLibrary.kt) extracts the matching files under `java.io.tmpdir`. Allow shared library loading there and preserve `META-INF/rsprot/` when shading.

Maven publication bundles the binaries by default. Use `bash gradlew -PbundleUpdateNatives=true :protocol:jar` for the JAR alone. For CPU-only publication set `-PbundleUpdateNatives=false` or `RSPROT_BUNDLE_NATIVES=false` for the install script.

<details>
<summary>OpenRune launch example and local native development</summary>

```bash
cd /mnt/SSD2/repos/OpenRune-Server
fork=/mnt/SSD2/repos/rsprot
bash gradlew --no-configuration-cache -I "$fork/update-benchmark/local.gradle" \
  -Drsprot.repo="$fork/build/update-repository" -Dnet.rsprot.updateBackend=gpu run
```

`python3 update-native/build.py` builds a local JNI library with a C++17 compiler and shader tools. Add `--simd-only` to skip Vulkan. Use `-Dnet.rsprot.nativeDirectory=/absolute/path/to/update-native/build` to override bundled binaries for development.

</details>

## Packaged JAR parity

Each runner generates a fresh **standard Kotlin reference for each tested revision**. The [consumer](update-benchmark/consumer/build.gradle.kts) compiles the driver separately against each desktop module in the Maven repository. The reference calls the world entity, player and NPC protocols in order on one thread, bypassing shared packets and joint assembly. The visibility case uses the equivalent Kotlin predicate.

[The replay](update-benchmark/packaged.py) runs the combined Kotlin path, SIMD with one and four workers, and software Vulkan against that revision's reference. Each run starts from a fresh scene and uses the same JARs and actor changes. The [verifier](update-benchmark/verify.py) compares a SHA-256 digest per tick over packet lengths, every payload byte and the ordered observer state. It checks native execution counters and GPU transfers so an unexpected fallback fails. The separate component tests still check protocol behaviour independently of backend agreement.

| Run | Scene | Captures per backend |
|---|---|---:|
| Push or pull request | One cycle of nine scenarios, 64–400 players. Zones adds 15,964 remote NPCs | 72 |
| Manual or release | 2,000 players and 10,000 NPCs, or 25,964 NPCs for zones | 240 |
| Optional physical GPU | Full scene with default and forced portable dispatch | 240 per shader path |

Linux uses Mesa Lavapipe. Windows and macOS use [SwiftShader](https://github.com/google/swiftshader). The Mac jobs also load the bundled MoltenVK runtime. To test a physical device, dispatch the workflow on a trusted runner labelled `rsprot-gpu` and the platform.

```bash
bash update-benchmark/install.sh --parity
bash gradlew -p update-benchmark/consumer prepareReplay
python3 update-benchmark/packaged.py linux-x64             # small scenes
python3 update-benchmark/packaged.py linux-x64 --full      # full software replay
python3 update-benchmark/packaged.py linux-x64 --hardware  # physical GPU
```

**Adding a revision.** The [installer](update-benchmark/install.sh) discovers model modules with `ResidentUpdates.kt`. Revisions without a resident implementation keep their regular encoders and unit tests. Once a revision adds resident support, CI compiles and replays it independently. If its API or expected native coverage changes, adapt the driver or assertions. No checked-in packet hashes need updating. Results are under `update-benchmark/consumer/build/replay/<revision>/<profile>/`. The stock performance comparison below remains separate.

## Reproduce the results

Run on Linux from a checkout containing the stock commit. Use JDK 21 with the Gradle JDK 11 toolchain, a C++17 compiler, Python 3 and the Vulkan shader tools. Choose CPU IDs available on the host.

```bash
bash update-native/build.sh
bash update-benchmark/prepare.sh
out=build/update-benchmark
python3 update-benchmark/run.py "$out" --cores 4,1,2,3
python3 update-benchmark/summarize.py "$out"
```

The [driver](update-benchmark/UpdateBenchmark.kt) runs a separate JVM per configuration with `-Xbatch -Xms2g -Xmx3g`. Each timed run uses 5 setup ticks, an 8-tick capture, 128 warm-up ticks, 64 measured ticks and another 8-tick capture. The five correctness scenarios use eight warm-up and eight measured ticks. p95 uses nearest rank. These single-fork results depend on machine load and scene layout.

All 56 configurations matched the single-thread stock captures before and after timing. The driver checked packet contents, ordered player and NPC lists, world IDs, removals, radius and empty flags. Aggregate output lengths matched for all 1,624 measured ticks. The separate parity replay hashes every tick.

### Profiling the update

With `RSPROT_PROFILE=1`, the CSV splits joint update time into `players_ns`, `npcs_ns` and `shared_ns`. Player and NPC totals each include their own host staging, publication and finish work. On Vulkan, they also include their packet dispatch. The timestamp barrier serializes those two dispatches only during profiling. Shared time includes world updates, validation, transfer, actor changes, zone maintenance and remaining synchronization. The SIMD dispatch processes both kinds of actor together, so its duration stays in shared time. The three totals plus `outside_update_ns` equal `total_ns`. The other columns break down those same intervals.

Keep diagnostic runs separate from timing samples. Use `simd` in both commands to profile CPU SIMD.

```bash
mkdir -p build/profile
cp build/update-benchmark/{*.cp,*-stock-1.txt} build/profile/
RSPROT_PROFILE=1 python3 update-benchmark/run.py build/profile \
  --modes gpu --workers 1 --cases full mixed churn >build/profile/run.log 2>&1
python3 update-benchmark/profile.py build/profile/run.log build/profile \
  --backend gpu --output build/profile/ticks.csv
```

### Component benchmarks

Revision 243 also has separate [player](protocol/osrs-243/osrs-243-desktop/src/benchmarks/kotlin/net/rsprot/protocol/game/outgoing/info/PlayerInfoBenchmark.kt) and [NPC](protocol/osrs-243/osrs-243-desktop/src/benchmarks/kotlin/net/rsprot/protocol/game/outgoing/info/NpcInfoBenchmark.kt) benchmarks. They use their own scenarios and JVM forks. The tables above report the combined update loop.

The native kernels adapt the [IspcSharp RSProt experiment](https://github.com/JayArrowz/IspcSharp/tree/eefdf81fd7d99ec4ec2604fd11e422aef0ae3ce7/benchmarks/Rsprot) under the [MIT license](update-benchmark/LICENSE-IspcSharp).
