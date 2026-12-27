# Player and NPC updates in RSProt

**2,000 players, 10,000 NPCs, revision 243 desktop.** With one calling thread the RTX 3080 completed Full in **2.930 ms**, Mixed in **1.968 ms** and Churn in **4.109 ms** at the median. All three used joint resident assembly on every measured tick. On Mixed the new median is 42% below the earlier 3.408 ms shared-packet result. End-to-end updates still exceed 1 ms.

[Profiling](#profiling-the-update) · [Visibility, instances and masks](#visibility-instances-and-masks) · [Setup](#using-the-fork) · [Validation](#validation-and-reproduction)

## Measurements

Each cell gives **median / p95 in milliseconds** and median speedup over stock with the same worker count. The timer covers mutations, world entity updates, players, NPCs, packet retrieval, length reads, consumption and release. Gameplay, sockets, encryption and hashing are outside the timer. GPU timings use a single calling thread with profiling disabled.

### Single thread

| Scenario | Stock RSProt | Kotlin | AVX2 | Vulkan |
|---|---:|---:|---:|---:|
| Full | 116.305 / 145.788 | 11.890 / 12.846 · 9.78× | 11.307 / 12.198 · 10.29× | **2.930 / 4.454 · 39.70×** |
| Mixed | 87.433 / 88.448 | 2.643 / 3.058 · 33.08× | 2.779 / 3.895 · 31.46× | **1.968 / 2.355 · 44.42×** |
| Churn | 112.262 / 117.459 | 40.149 / 42.462 · 2.80× | 50.177 / 53.449 · 2.24× | **4.109 / 5.245 · 27.32×** |

### Four CPU workers

| Scenario | Stock RSProt | Kotlin | AVX2 |
|---|---:|---:|---:|
| Full | 51.652 / 55.115 | **10.041 / 11.611 · 5.14×** | 10.272 / 13.817 · 5.03× |
| Mixed | 34.203 / 38.071 | **3.568 / 8.697 · 9.59×** | 3.906 / 9.155 · 8.76× |
| Churn | 50.037 / 56.821 | **16.019 / 18.861 · 3.12×** | 19.555 / 21.223 · 2.56× |

### Speedup over stock with the same worker count

Each block is approximately 1×. The number next to each backend is the worker count.

```text
Full
  Kotlin  1   9.78×  ██████████
  AVX2    1  10.29×  ██████████
  Vulkan  1  39.70×  ████████████████████████████████████████
  Kotlin  4   5.14×  █████
  AVX2    4   5.03×  █████

Mixed
  Kotlin  1  33.08×  █████████████████████████████████
  AVX2    1  31.46×  ███████████████████████████████
  Vulkan  1  44.42×  ████████████████████████████████████████████
  Kotlin  4   9.59×  ██████████
  AVX2    4   8.76×  █████████

Churn
  Kotlin  1   2.80×  ███
  AVX2    1   2.24×  ██
  Vulkan  1  27.32×  ███████████████████████████
  Kotlin  4   3.12×  ███
  AVX2    4   2.56×  ███
```

[Raw nanosecond samples](update-benchmark/samples.csv) · [Summary](update-benchmark/timings.csv) · [Capture digests and path counters](update-benchmark/parity.csv) · [Kotlin driver](update-benchmark/UpdateBenchmark.kt)

## Profiling the update

The previous and current GPU columns use median / p95 in ms. Previous means this fork immediately before the profiling changes. The final column is the published single-thread median from [IspcSharp Resident.md](https://github.com/JayArrowz/IspcSharp/blob/eefdf81fd7d99ec4ec2604fd11e422aef0ae3ce7/benchmarks/Rsprot/Resident.md). Each column comes from a separate run.

| Scenario | Previous RSProt GPU | Current RSProt GPU | Median reduction | IspcSharp joint, published |
|---|---:|---:|---:|---:|
| Full | 5.917 / 7.490 | 2.930 / 4.454 | 50.5% | 2.187 |
| Mixed | 4.095 / 4.837 | 1.968 / 2.355 | 51.9% | 1.419 |
| Churn | 7.801 / 12.893 | 4.109 / 5.245 | 47.3% | 1.748 |

### Where Mixed lost time

The shared encoder could reuse a few distinct packets for each group of 16. The first resident implementation classified 2,047 player slots per viewer, produced individual rows and mirrored both player bitmaps even when membership stayed fixed. It also rebuilt ordered player lists and allocated pooled world packets for 2,000 empty worlds. The median rose from 3.408 to 4.095 ms. The shared build has no comparable stage trace, so the exact share of that increase due to each stage is unknown. During profiling, the old Mixed upload took 0.024 ms and GPU commands took 0.851 ms. Preparing the change log and publishing the rows together took 2.005 ms. That pair now takes 0.747 ms. Mixed still performs resident selection and encoding every tick.

### Host intervals

Clock readings in ms from a separate instrumented replay. **Submit and wait includes device execution**, the fence, retrieval of timestamp queries and diagnostic output. Outside update includes mutations, packet retrieval, consumption, release and the host log write. Finish includes both protocols' cleanup. Medians are computed independently, so adding cells will not in general recover the median tick time.

| Scenario | Build | World | Prepare | Submit and wait | Publish | Finish | Outside update | Whole tick |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| Full | Before | 0.470 | 1.542 | 1.276 | 1.447 | 0.943 | 0.360 | 6.076 |
| Full | After | 0.053 | 0.700 | 1.055 | 0.588 | 0.221 | 0.304 | 2.948 |
| Mixed | Before | 0.374 | 1.219 | 1.071 | 0.725 | 0.497 | 0.318 | 4.205 |
| Mixed | After | 0.050 | 0.456 | 0.585 | 0.287 | 0.227 | 0.260 | 1.894 |
| Churn | Before | 0.375 | 1.822 | 1.403 | 3.024 | 0.496 | 0.413 | 7.695 |
| Churn | After | 0.050 | 0.988 | 1.284 | 1.234 | 0.281 | 0.383 | 4.128 |

### Vulkan timestamps

The command intervals include pipeline dependencies. The two packet dispatches can overlap. The combined packet interval runs from the end of zone work until both packet passes have completed. The GPU total uses the first and last timestamps of each tick. The right column quotes the corresponding [IspcSharp command profile](https://github.com/JayArrowz/IspcSharp/blob/eefdf81fd7d99ec4ec2604fd11e422aef0ae3ce7/benchmarks/Rsprot/Resident.md).

| Scenario | Build | Transfer | Clear and changes | Zones | Both packets | GPU median / p95 | IspcSharp GPU median |
|---|---|---:|---:|---:|---:|---:|---:|
| Full | Before | 0.029 | 0.056 | 0.008 | 0.825 | 0.918 / 1.502 | 0.685 |
| Full | After | 0.029 | 0.059 | 0.008 | 0.793 | 0.890 / 0.933 | 0.685 |
| Mixed | Before | 0.024 | 0.032 | 0.011 | 0.783 | 0.851 / 0.866 | 0.464 |
| Mixed | After | 0.022 | 0.017 | 0.007 | 0.471 | 0.517 / 0.521 | 0.464 |
| Churn | Before | 0.033 | 0.079 | 0.017 | 0.889 | 1.019 / 1.039 | 0.600 |
| Churn | After | 0.028 | 0.086 | 0.019 | 0.962 | 1.095 / 1.694 | 0.600 |

[Before profile](update-benchmark/profile-before.csv) · [After profile](update-benchmark/profile-after.csv) · [Extraction script](update-benchmark/profile.py)

**Churn took longer on the device.** Its GPU median increased from 1.019 to 1.095 ms and its device p95 rose from 1.039 to 1.694 ms in these profiles. The shader now reports exact observer changes. Host publication fell from 3.024 to 1.234 ms, and the uninstrumented end-to-end median and p95 both improved. A useful next measurement would separate the cost of producing these deltas from the cost of the new visibility and mask checks.

### Why the experiment is still faster

IspcSharp's benchmark adapter uses dense indices and a fixed root world. It writes changes directly from selected setters and specialises a small set of masks. It used JBR 25, two forks and 192 warm-up ticks. The RSProt fork uses Corretto 21, one fork and 128 warm-up ticks. These differences limit how much of the timing gap can be attributed to the code alone.

- RSProt inspects live Kotlin objects, checks eligibility and preserves the original desktop codec caches. Full uploads 638 kB of accepted changes per tick versus 384 kB in the experiment. Even so, the measured transfer interval is small relative to preparation and packet production.
- The GPU handles sparse actor IDs, maintains zone insertion order and emits observer changes for the server. Churn still costs 1.234 ms at publication versus 0.287 ms for Mixed. The JVM must keep NPC observer sets, counts and appearance versions correct for gameplay and the next regular update.
- The RSProt timer includes the world entity stream for all 2,000 viewers. The experiment's quoted 0.685 ms covers GPU commands on Full. Its complete one-thread update took 2.187 ms.

### Changes driven by the profile

1. Stage player fields, NPC changes and player bodies in smaller loops. Keep the direct input view for the lifetime of the scene. Check persistent NPC masks at import and on relevant changes. Keep the player tracking check on every tick because reconnects invalidate history between uploads.
2. Skip pooled buffer recycling for an empty world packet. Process the final removal normally when the last world disappears.
3. Write contiguous 16-byte validation headers. Store optional lists separately and skip writes and host reads of unchanged lists. Supported NVIDIA subgroups use ballots to assemble player bitmaps. The portable shader builds the same bitmaps in shared memory.
4. Keep membership and stationary bitmaps authoritative on the JVM. Expand ordered player indices only on a server read or a return to normal encoding. Skip appearance scans on unchanged rows without appearance updates.
5. Compute added and removed NPC slots with the device reverse lookup, copy changed lists in bulk and [merge observer deltas](protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/npcinfo/NpcObserverChanges.kt) across 64 consecutive viewers. A teleport that re-adds the same NPC leaves observer counts unchanged. Ordinary worker updates retain atomic read-modify-write operations.

## What the scenarios do

All runs use the same actor counts. Local visibility determines which actors each packet describes. A group of 256 players includes the viewer and 255 neighbours. Adaptive resizing can temporarily allow more neighbours.

| Scenario | Changes per tick | GPU mode, observer ticks with complete packet assembly |
|---|---|---:|
| Full | Seven groups of 256 players. The other 208 players cover 73 smaller rooms. Each room has 125 NPCs. All actors move and speak. One quarter of players change colour, half change sequence and one eighth receive a hit. | 128,000 / 128,000 |
| Mixed | 125 groups of 16 players and 80 NPCs. Half of each population walks and one eighth speaks. | 128,000 / 128,000 |
| Churn | 80 groups starting at 25 players and 125 NPCs. Players switch rooms, planes, coarse regions and hidden state. NPCs walk or teleport across zones. Up to 157 NPCs compete for 149 places. Appearance changes, hits, speech and sequences exercise both lists. | 128,000 / 128,000 |
| Transition | Mixed plus appearance and tint changes, hiding, reappearance and same-index NPC replacement in one area. Only NPC replacement interrupts joint residency. Unaffected groups use shared packets on that tick. | 15,984 / 16,000 |
| Dynamic | A changing per-viewer NPC filter, logout and reallocation, reconnect, two world entities, transfers, specific NPCs, high IDs, equipment, chat, hits, headbars, face targets, exact movement, animations, transparency, freezes, NPC customisations and other masks. | 0 / 16,000 |
| Visibility | Mixed plus changing per-viewer NPC exclusions, specific visibility, player chat, spot animations, headbars, tinting, exact movement, equipment colour and persistent NPC customisations. Stock uses the equivalent Kotlin predicate. | 16,000 / 16,000 |
| Resize | Groups of 400, adaptive radii, priority overrides and a rotating sixteenth moving between rooms. | 16,000 / 16,000 |
| Packed | Seven groups of 256 and one of 208 with changing movement and masks. Some NPC groups have no viewers. | 16,000 / 16,000 |

Only Full, Mixed and Churn have enough warm-up and samples for the timing tables. The last five cases are parity checks. The assembly counter counts observer ticks. Each selected observer gets both player and NPC packets. Dynamic also has six player-only resident ticks, which are excluded from the joint counter.

## Resident pipeline

[Change-log format, buffer layout and adding masks](update-native/resident/README.md)

```text
Kotlin setters → changed actor records → one Vulkan queue submission
                                          ├─ retire transient state
                                          ├─ apply changes and order zones
                                          ├─ player visibility, history and packet
                                          └─ NPC selection, history and packet
                                     → fence → validate both frames
                                     → publish Netty views and mirror observer state
```

1. **Actor changes and spatial index.** [ResidentUpdates.kt](protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/ResidentUpdates.kt) compares player coordinates, priorities, view settings and build areas. NPC setters mark changed indices. Each changed player uses 64 bytes and each changed NPC 48 bytes, plus variable data. [Changes](update-native/resident/changes.comp) and [zones](update-native/resident/zones.comp) update device-local actors and compact zone vectors in insertion order. This preserves the order of NPCs that have the same priority, even if the GPU processes the changes out of order.
2. **Visibility and history.** [Players](update-native/resident/players.comp) retain high/low resolution, stationary flags and the last appearance version for every observer/target pair. [NPC selection](update-native/resident/select.glsl) searches 49 zones, tests footprints, ranks retained NPCs above new ones and preserves first-minimum replacement order. A workgroup builds its reverse lookup from up to 149 previous IDs. The GPU computes removals, additions and the next ordered list.
3. **Encoding and publication.** The change kernels produce movement codes and mask variants. The revision codecs supply variable appearance and facing bodies and opaque variants for additional masks. The GPU orders the mask fields, writes transformed values, combines player skip runs across lanes, aligns each of four passes and [packs NPC updates](update-native/resident/npcs.comp), including variable-width IDs and clocks. [The runtime](update-native/resident.h) submits both packet dispatches on one queue with one fence. Players use 256 lanes on supported NVIDIA hardware, NPCs use 128. The portable kernels use 128 lanes. Output headers identify which player bitmaps and NPC lists the JVM needs to read.

### Visibility, instances and masks

| Scenario | Joint ticks | Player-only ticks | Mean upload per tick | Mean packet bytes per tick |
|---|---:|---:|---:|---:|
| Full | 64 / 64 | 0 / 64 | 638,008 B | 11,237,361 B |
| Mixed | 64 / 64 | 0 / 64 | 350,008 B | 210,500 B |
| Churn | 64 / 64 | 0 / 64 | 534,088 B | 3,926,636 B |
| Transition | 7 / 8 | 0 / 8 | 2,589,280 B | 210,540 B |
| Dynamic | 0 / 8 | 6 / 8 | 4,335,677 B | 919,506 B |
| Visibility | 8 / 8 | 0 / 8 | 482,764 B | 528,049 B |
| Resize | 8 / 8 | 0 / 8 | 428,008 B | 12,237,145 B |
| Packed | 8 / 8 | 0 / 8 | 428,008 B | 9,589,550 B |

Upload counts include accepted changes, history imports and shared packet copies. They exclude generic bit streams, rejected dispatches and output writes. Packet lengths include world entities. Login, reconnect and mode changes can make history imports much larger than a steady-state change log.

| Server feature | Execution in GPU mode |
|---|---|
| Specific NPC visibility | Existing `setSpecific` and `clearSpecific` calls dirty the affected NPC. Kotlin intersects those bits with any explicit exclusions. The resident selector checks visibility before ranking. |
| Custom visibility expressed as exclusions | Pass [NpcVisibilityFilter](protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/npcinfo/NpcVisibilityFilter.kt) to `NpcInfoProtocol` as the filter. Both streams stay resident when the rest of the scene is eligible. |
| Arbitrary `NpcAvatarFilter.accept` callback | Publish player state first. Kotlin then invokes the original callback in the NPC protocol, in its original order. It may read freshly published player lists or other mutable server state. The GPU still handles eligible player rows and generic bit writes. |
| Active world entities | Kotlin resolves instance visibility and world centres. The GPU uses these for player packets. Kotlin still owns per-world NPC lists, coordinate transforms and packet streams. Full joint residency would require independent histories and output slots per viewer and visible world. |
| Additional masks | The desktop writer serializes up to six player variants and three NPC variants per changed actor. The GPU selects the correct variant, packs movement and appends mask bytes. This covers combinations including chat with capture disabled, global tint, freezes, transparency, exact movement, spot animations, headbars, non-ASCII speech, names, combat levels and NPC customisations. |
| Unsupported combinations | Personal tints, source-specific hit or headbar colours requiring an additional variant, capture side effects, oversized masks, custom writers without desktop support and nonstandard NPC capacities can require regular encoding. The original writer remains available. |

For example, a server that already tracks quest exclusions can update the filter on its communication thread before `infoProtocols.update()`.

```kotlin
val visibility = NpcVisibilityFilter()
// Supply visibility as the filter when constructing NpcInfoProtocol.
visibility.setHidden(playerIndex, npcIndex, true)
visibility.setHidden(playerIndex, npcIndex, false)
// Clear the corresponding entries when either slot is released.
visibility.clearPlayer(playerIndex)
visibility.clearNpc(npcIndex)
```

The optional filter keys entries by index. Clear them before index reuse. Existing callbacks require no API changes. A general Kotlin callback cannot execute in a Vulkan shader. Precomputing its result is appropriate only when it can be represented by visibility data known before submission.

### Limits and recovery

- Joint residency requires 64 or more revision 243 desktop viewers, root-world build areas, up to one private player priority override per viewer, normal NPC priority, a three-zone search radius and the standard 149-slot cap. The compact encoder handles movement, sequences, facing, short speech and small hits. Cached appearances allow 144 encoded bytes. Writer variants allow 255 bytes per player mask and 112 per NPC mask.
- Each row supports 508 players, 149 NPCs, 1,024 scanned candidates and 29,000 packet bytes. The device index holds 8,192 zone keys with bounded probing and 256 occupants per zone. Oversized frames are rejected before publication. Login, reconnect, NPC allocation and reuse can interrupt residency. A shared or ordinary tick maintains authoritative state.
- After a missed tick, mode change, rejected frame or change of protocol owner, the next eligible dispatch imports history from Kotlin. A joint import copies 17.17 MiB plus actor data. A player-only import copies 16 MiB plus player data. Two outstanding retained frames can also force regular encoding.

### Other optimisations in this fork

1. [Shared update writers](protocol/src/main/kotlin/net/rsprot/protocol/update/UpdateBatch.kt) buffer CPU fields in a register. SIMD aligns four AVX2, eight AVX-512F or two NEON lanes before merging shared words in order. Very short fields stay on the JVM. Custom codecs that seek or read back a prefix materialize it before continuing.
2. [Player candidate masks](protocol/src/main/kotlin/net/rsprot/protocol/update/PlayerCandidates.kt) group player indices by 32-tile cells. A required set keeps coarse region changes and world entities visible to the search. The revision's own test decides promotions. Ordered bitsets combine stationary runs and preserve the four byte-aligned passes.
3. [NPC membership](protocol/src/main/kotlin/net/rsprot/protocol/update/NpcMembership.kt) uses a generation per worker and world to distinguish retained IDs, selected priority groups and reused IDs. Active worlds stay sorted. Revision 243 combines short NPC movement fields and caches the player movement code once per actor.
4. [Revision 243 orchestration](protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/InfoProtocols.kt) resolves world changes before membership. Arbitrary callbacks keep ordered player and NPC submissions. The explicit exclusion filter permits joint submission. The regular path remains available for every original mask and client codec.
5. [Shared packets](protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/StablePackets.kt) require at least 64 viewers, desktop clients in a root world, normal NPC rules, a 15-tile view, tracked appearances and unchanged ordered membership. A cell must fit inside each observer's current view and build area. Neighbouring footprints must stay out. Personal hits get distinct rows. Different NPC order or previous stationary bits also prevent sharing. Changed groups can run alongside stable groups. Global coarse changes, active world entities, capture modes or custom filters can disable this optimization.
6. Existing desktop writers opt in to shareable flags. They serialize a template once per actor and retain the observer-specific route for conditional masks. A new mask can use the normal writer immediately. Opt into templates only after verifying its bytes and side effects for every observer. A template over 1,023 bytes or a complete packet over 8 KiB uses the normal encoder. No packet is truncated.
7. [Vulkan runtime](update-native/gpu.h) and [shader](update-native/pack.comp) use one compute queue, reusable resources and a single fence per submission. A 128-lane workgroup owns each distinct packet. One lane encodes ordered control bits and all lanes distribute the mask writes. Generic bit streams use 8 KiB windows and can span multiple windows or batches. Partial ticks can require multiple submissions.
8. [Worker batching](protocol/src/main/kotlin/net/rsprot/protocol/update/UpdateJobs.kt) groups jobs into about four chunks per worker on known executors. Explicit protocol workers still participate. The GPU default stays on the calling thread.

The shared bit writers and backend flag apply to revisions 221–243. Joint batching through `InfoProtocols` starts at 235, the player candidate index at 237 and NPC generation tracking at 239. Resident selection, complete shared packets and mapped output currently target 243 desktop. Older protocols still use their own masks and packet layouts.

## Using the fork

Choose one JVM property before creating the first protocol. The choice is process-wide and requires a restart to change. Existing `infoProtocols.update()` calls are unchanged.

| JVM option | Runtime |
|---|---|
| `-Dnet.rsprot.updateBackend=cpu` | Default Kotlin path, no native dependency |
| `-Dnet.rsprot.updateBackend=simd` | Native SIMD. Runtime dispatch prefers AVX-512F, then AVX2 on x64, or NEON on AArch64. |
| `-Dnet.rsprot.updateBackend=gpu` | Physical Vulkan compute device. Discrete adapters are preferred. |

`UpdateBackend.implementation` reports the selected implementation. The supplied JNI build targets Linux and requires a JDK, C++17 and a little-endian host. The Vulkan build also requires Vulkan headers, the loader, a physical Vulkan 1.1 compute device with at least 32 KiB of shared memory per workgroup and `glslangValidator`. No .NET runtime or IspcSharp package is required. AVX2 and the RTX 3080 were exercised here. AVX-512 and NEON need hardware runs.

```bash
# From this checkout with JAVA_HOME set
bash update-native/build.sh
# For a machine without Vulkan, use bash update-native/build.sh --simd-only instead.
bash update-benchmark/install.sh
```

The install script publishes revision 243 and its dependencies to `build/update-repository` under this checkout. It preserves the version that OpenRune requests and leaves the normal Maven local cache alone. For an already configured OpenRune checkout, the Gradle init script can select these artifacts without editing the server.

```bash
cd /mnt/SSD2/repos/OpenRune-Server
fork=/mnt/SSD2/repos/rsprot
bash gradlew --no-configuration-cache -I "$fork/update-benchmark/local.gradle" \
  -Drsprot.repo="$fork/build/update-repository" \
  -Drsprot.library="$fork/update-native/build" -Dnet.rsprot.updateBackend=gpu run
```

For a packaged server, include the fork's matching RSProt artifacts on the classpath and supply `-Djava.library.path=/path/to/update-native/build` for native modes. A native library alone cannot replace the original JARs.

### Compatibility and ownership changes

- An invalid selection, missing native library or unsupported device fails initialization. Native execution errors propagate. Parallel worker failures previously kept inside ignored futures now surface to the caller.
- GPU packets can be read-only views. Use normal Netty retain and release semantics. Never mutate payload bytes or reuse a released reference. Each mapped frame stays pinned until every outstanding send for that frame releases its reference. Two stalled resident frames disable resident publication until one is freed. Shared rows use a separate pair of frames. The mapped views bypass the ordinary packet recycler.
- Once a resident scene is created, the Vulkan buffers request **111.6 MiB device-local** and **422.3 MiB host-visible** memory in total, including the original shared and generic paths. The two pairs of mapped player/NPC frames account for 317.1 MiB. These sizes exclude driver overhead and JVM scratch space. Actual VRAM placement depends on the driver. Each protocol using the resident path also has a 16 MiB input buffer and a 17.17 MiB history import buffer.
- GPU output ownership is checked by reference counts. Servers retaining an untracked raw NIO pointer after releasing the Netty buffer can observe overwritten data. The existing CPU paths continue to return conventional Netty packets.
- Install the full set of matching modules together. Recompile custom NPC resolution encoders against the new interface so they inherit its default opt-out. The custom writer template hook defaults to disabled. Rebuild the JNI library for the new resident frame format. A mismatched binary lacks the residentV2 entry point.

## Validation and reproduction

Stock is unmodified `accd0e79f8cc1970fc0e886233563d0e665c87a5`. Linux x64, Ryzen 9 5900X, NVIDIA GeForce RTX 3080, Corretto 21.0.13.1. One JVM per scenario and mode, `-Xbatch -Xms2g -Xmx3g`. The single thread used CPU 4 and the four-worker pool used CPUs 4, 1, 2 and 3. Each timed run used 5 setup ticks, an 8-tick capture, 128 warm-up ticks, 64 measured ticks and another 8-tick capture. Short correctness runs used 8 warm-up and 8 measured ticks. p95 uses nearest rank. These single-fork measurements are directional. Builds ran in the background during parts of the comparison.

All 56 configurations matched the corresponding single-thread stock captures. The driver hashed length-prefixed packet contents, ordered player and NPC lists, world IDs and removals, radius and empty flags in both captures. It also compared aggregate output length for each of 1,624 measured ticks. The timed loop reads packet lengths only. These captures cover representative revision 243 masks and lifecycle changes. They cannot establish parity across every protocol, driver or live world.

The [untimed replay](update-benchmark/verify.py) also read and hashed every payload byte and ordered list for 232 ticks per backend. Kotlin, AVX2 and Vulkan matched the [stock digest for every tick](update-benchmark/every-tick.csv) on one worker. This separate replay uses eight warm-up ticks, then 64 ticks for each performance case and eight for each coverage case. It exercises a repeated eight-tick pattern.

**CPU control.** The main run recorded 11.890 ms for Full on one Kotlin worker, above the previous report’s 10.316 ms. A [separate control](update-benchmark/full-cpu-control.csv) repeated Full with the preceding and current builds in old, new, new, old order on CPU 4. The old medians were 11.965 and 11.778 ms. The new medians were 11.185 and 10.220 ms. This did not reproduce a consistent slowdown. The main table retains the original run.

The shared protocol tests and all 399 desktop info tests across revisions 221–243 passed. The mapped-packet test runs only in GPU mode. Revision 243 ran on Kotlin, AVX2 and the RTX 3080. Forcing the portable shared-memory shaders on that GPU also reproduced the eight stock traces. All eight resident shader binaries passed `spirv-val` for Vulkan 1.1. Other GPU vendors remain untested.

[ResidentUpdatesTest](protocol/osrs-243/osrs-243-desktop/src/test/kotlin/net/rsprot/protocol/game/outgoing/info/ResidentUpdatesTest.kt) compares the joint path with individual protocol calls. It covers sparse IDs up to player 2,047 and NPC 65,534, each NPC type and spawn-clock width, actor reuse, multi-tile visibility, crawl and run, cached facing and speeds, equipment changes, overlapping speech and facing, retained buffers and recovery after overfilling a zone with 257 NPCs. It checks observer counts, registrations, specific visibility, high-index exclusions, promotion after suppressed speech and head-icon resets as well as bytes. The tests assert the expected resident ticks so a silent fallback cannot pass as resident coverage.

**OpenRune integration.** A temporary checkout of `d080079f` compiled the full `:api:net:compileKotlin` module against this fork. The original server checkout was unchanged. To generate missing Kotlin tables, the temporary cache task used the config, defaults and game-value archives (2, 17 and 24) from [OpenRS2 cache 2807](https://archive.openrs2.org/caches/runescape/2807), with empty indexes for omitted archives. Only server table generation ran successfully. The full cache build hit unrelated client script errors, and the server-only generation skipped maps and client packing. This verifies compile-time integration. A live server, full game cache and socket load were outside this run.

```bash
# Run from this checkout with JDK 21 on PATH and the Gradle Java 11 toolchain available.
bash update-native/build.sh
bash update-benchmark/prepare.sh
python3 update-benchmark/run.py build/update-benchmark --cores 4,1,2,3
python3 update-benchmark/summarize.py build/update-benchmark
# Hash every tick separately without including hashing in performance measurements.
for backend in stock cpu simd gpu; do
  python3 update-benchmark/verify.py build/update-benchmark "$backend" --output build/verify
done

# Keep diagnostic runs separate from the timed files.
mkdir -p build/profile
cp build/update-benchmark/{*.cp,*-stock-1.txt} build/profile/
RSPROT_PROFILE=1 python3 update-benchmark/run.py build/profile --modes gpu --cases mixed full churn \
  >build/profile/run.log 2>&1
python3 update-benchmark/profile.py build/profile/run.log build/profile --output build/profile/ticks.csv

# Optional portable check. Use a second results directory to preserve the timing files.
mkdir -p build/portable
cp build/update-benchmark/{*.cp,*-stock-1.txt} build/portable/
RSPROT_PORTABLE=1 python3 update-benchmark/run.py build/portable --modes gpu

for mode in cpu simd gpu; do
  bash gradlew -I update-benchmark/test.gradle \
    -Dnet.rsprot.updateBackend="$mode" -Drsprot.library="$PWD/update-native/build" \
    :protocol:test --tests '*Update*Test' \
    :protocol:osrs-243:osrs-243-desktop:test --tests '*info.*'
done
```

Choose core IDs allowed by the host. The stock commit must be present locally. The driver and resident kernels are adapted from the [IspcSharp RSProt benchmark](https://github.com/JayArrowz/IspcSharp/tree/eefdf81fd7d99ec4ec2604fd11e422aef0ae3ce7/benchmarks/Rsprot) under its [MIT license](update-benchmark/LICENSE-IspcSharp).
