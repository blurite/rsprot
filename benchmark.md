# Player and NPC updates in RSProt

**2,000 players and 10,000 NPCs on revision 243 desktop.** The RTX 3080 took **2.587 ms for Full, 1.660 ms for Mixed and 3.263 ms for Churn** at the median. With one worker, AVX2 Churn fell from 50.177 to **9.979 ms**. Both backends selected and encoded players and NPCs together on all 64 measured ticks in each workload. No end-to-end median reached 1 ms.

[Profiling](#profiling-the-update) · [Visibility, instances and masks](#visibility-instances-and-masks) · [Setup](#using-the-fork) · [Validation](#validation-and-reproduction)

## Measurements

The timings below are from Linux x64 build `1bca645e`, before the cross-platform packaging changes. The [packaged JAR checks](#packaged-jar-parity) measure correctness. No timings from software Vulkan enter these tables.

Each cell gives **median / p95 in milliseconds** and median speedup over stock with the same worker count. The timer covers mutations, world entity updates, players, NPCs, packet retrieval, length reads, consumption and release. Gameplay, sockets, encryption and hashing are outside the timer. GPU timings use a single calling thread with profiling disabled.

### Single thread

| Scenario | Stock RSProt | Kotlin | AVX2 | Vulkan |
|---|---:|---:|---:|---:|
| Full | 119.243 / 122.208 | 10.800 / 11.925 · 11.04× | 6.146 / 6.467 · 19.40× | **2.587 / 3.426 · 46.09×** |
| Mixed | 86.953 / 89.299 | 2.621 / 3.229 · 33.18× | 2.450 / 2.850 · 35.49× | **1.660 / 2.300 · 52.39×** |
| Churn | 112.670 / 116.891 | 38.444 / 40.061 · 2.93× | 9.979 / 10.415 · 11.29× | **3.263 / 3.991 · 34.53×** |

### Four CPU workers

| Scenario | Stock RSProt | Kotlin | AVX2 |
|---|---:|---:|---:|
| Full | 49.478 / 52.393 | 10.256 / 13.063 · 4.82× | **5.013 / 6.242 · 9.87×** |
| Mixed | 32.341 / 37.380 | 3.381 / 8.642 · 9.57× | **2.125 / 3.641 · 15.22×** |
| Churn | 46.582 / 52.932 | 14.659 / 17.176 · 3.18× | **6.974 / 8.320 · 6.68×** |

### Speedup over stock with the same worker count

Each block represents approximately 1×. The number next to each backend gives the worker count.

```text
Full
  Kotlin  1  11.04×  ███████████
  AVX2    1  19.40×  ███████████████████
  Vulkan  1  46.09×  ██████████████████████████████████████████████
  Kotlin  4   4.82×  █████
  AVX2    4   9.87×  ██████████

Mixed
  Kotlin  1  33.18×  █████████████████████████████████
  AVX2    1  35.49×  ███████████████████████████████████
  Vulkan  1  52.39×  ████████████████████████████████████████████████████
  Kotlin  4   9.57×  ██████████
  AVX2    4  15.22×  ███████████████

Churn
  Kotlin  1   2.93×  ███
  AVX2    1  11.29×  ███████████
  Vulkan  1  34.53×  ███████████████████████████████████
  Kotlin  4   3.18×  ███
  AVX2    4   6.68×  ███████
```

[Raw nanosecond samples](update-benchmark/samples.csv) · [Summary](update-benchmark/timings.csv) · [Capture digests and path counters](update-benchmark/parity.csv) · [Kotlin driver](update-benchmark/UpdateBenchmark.kt)

## Profiling the update

The previous results come from [the preceding RSProt build](https://github.com/JayArrowz/rsprot/blob/d5f61dde1aec0cecf7dd63a5612b03fe29386f55/benchmark.md). Both RSProt columns give median / p95 in ms. The reference column gives the **published** [IspcSharp SIMD or joint GPU median](https://github.com/JayArrowz/IspcSharp/blob/eefdf81fd7d99ec4ec2604fd11e422aef0ae3ce7/benchmarks/Rsprot/Resident.md) with the same worker count. These are separate benchmark harnesses.

| Scenario | Backend | Previous RSProt | Current RSProt | Median reduction | IspcSharp reference |
|---|---|---:|---:|---:|---:|
| Full | AVX2 × 1 | 11.307 / 12.198 | 6.146 / 6.467 | 45.6% | 36.884 |
| Full | AVX2 × 4 | 10.272 / 13.817 | 5.013 / 6.242 | 51.2% | 20.590 |
| Full | GPU × 1 | 2.930 / 4.454 | 2.587 / 3.426 | 11.7% | 2.187 |
| Mixed | AVX2 × 1 | 2.779 / 3.895 | 2.450 / 2.850 | 11.8% | 7.643 |
| Mixed | AVX2 × 4 | 3.906 / 9.155 | 2.125 / 3.641 | 45.6% | 5.151 |
| Mixed | GPU × 1 | 1.968 / 2.355 | 1.660 / 2.300 | 15.7% | 1.419 |
| Churn | AVX2 × 1 | 50.177 / 53.449 | 9.979 / 10.415 | 80.1% | 26.992 |
| Churn | AVX2 × 4 | 19.555 / 21.223 | 6.974 / 8.320 | 64.3% | 15.306 |
| Churn | GPU × 1 | 4.109 / 5.245 | 3.263 / 3.991 | 20.6% | 1.748 |

### Why SIMD fell behind on Churn

The old SIMD path collected fields in Kotlin, crossed JNI to align batches of bits and merged the words in order. Churn changes the coarse position of some players, which disqualifies shared packets. The server still checked visibility, selected NPCs, built lists and assembled most fields in Kotlin for each viewer.

In a Flight Recorder run of the old single-worker Churn case, 430 of 600 sampled main-thread stacks included the bitcode phase. Low-resolution player handling appeared in 207 stacks, NPC computation in 159, visibility checks in 119 and native field packing in 61. These are overlapping inclusive counts from the latter half of matching execution and native samples. They identify where to look, without assigning exclusive time to methods. Full and Mixed already benefited from shared packets on that build.

The new [native SIMD scene](update-native/simd_scene.h) keeps actor state and ordered observer histories across ticks. It reads the same change log as Vulkan and compiles [the same movement and mask code](update-native/resident/actors.glsl). It needs no Vulkan device.

1. Compare 16-bit X and Z coordinates in AVX2, AVX-512BW or NEON lanes. Combine the results into 64-bit membership words and reject distant blocks by their bounds. Respect level, build area, priorities, hidden actors, instance visibility and the local player.
2. Intersect each of the four protocol passes with movement and membership changes. Count skipped actors with population counts and visit emitted events in increasing index order. Stream fields into a register and append actor mask variants after byte alignment.
3. Update only dirty NPC zones. Sort on arrival, select in the original zone order and use a per-thread reverse lookup for retained members. Wide footprints, custom distances and visibility exclusions receive exact per-actor checks. Reuse a retained NPC packet only after proving that the complete search window is visible, the ordered old lists match and no actor needs re-adding.
4. Split disjoint viewer ranges across the existing player protocol worker. Join before validating either frame. A single-thread worker renders the whole range in one call. The general SIMD field writer remains available when the scene cannot run.

### Why GPU Churn takes longer

Every tick changes visibility and forces new appearance decisions. NPCs change zones and compete for 149 places. RSProt must publish the resulting lists, observer counts, tracking bits and appearance versions to gameplay code. The GPU and the communication thread share that work.

In the new Churn profile, preparation and publication took **1.892 ms together** at the median, down from 2.074 ms. The GPU transfer interval took 0.028 ms. It accounts for only the device copy. Walking Kotlin objects, encoding bodies, copying the change log to mapped memory and waiting for completion also cost time. The whole GPU command sequence took **0.989 ms**, compared with 0.723 ms before.

- The previous JVM profile repeatedly sampled the appearance encoder during Churn. A colour-only edit now uses the position of the five reversed, transformed bytes in a uniquely owned desktop cache. Equipment, name changes, force-refresh changes and other layouts invalidate this shortcut. Publication still copies independent packet bytes.
- The change shader writes adjacent coordinate, visibility, movement-width and appearance-version arrays. Classification reads these arrays for the 2,047 potential targets. NPC selection carries the old rank into packet encoding, avoiding a second hash lookup.
- Header masks tell Kotlin which 64-player groups need a membership, appearance or stationary update. NPC removals use the previous JVM list. After one bulk copy, additions read the new JVM list. An experimental cache for grouping identical NPC changes gave inconsistent publication savings in paired trials and was dropped.

### Checking the Churn result

The 64-tick instrumented Churn run got slower overall, from 3.688 to 4.116 ms. Device time increased from 0.723 to 0.989 ms and publication rose from 1.082 to 1.124 ms. The main table uses uninstrumented runs. To check the discrepancy, I repeated Churn with **256 warm-up and 256 measured ticks per JVM**, pinned to CPU 4, in previous, current, current, previous order. I repeated that order with profiling enabled.

| [Longer Churn controls](update-benchmark/churn-gpu-control.csv) | Previous medians, ms | Current medians, ms |
|---|---:|---:|
| Whole tick, profiling off | 4.199 and 3.440 | 3.285 and 3.107 |
| Whole tick, profiling on | 4.079 and 4.659 | 3.211 and 3.133 |
| Preparation, profiling on | 0.968 and 1.158 | 0.488 and 0.418 |
| Publication, profiling on | 1.171 and 1.410 | 0.956 and 0.945 |
| GPU commands, profiling on | 0.880 and 0.935 | 0.818 and 0.836 |

Both longer comparisons support an end-to-end improvement. The isolated GPU result varied with the run. Median SM clocks sampled every 50 ms during the longer profiles ranged from 1,110 to 1,335 MHz. Clocks were free to vary. The strongest repeatable saving came from preparing appearance changes. To close more of the gap, the next step is to profile observer tracking and packet ownership with a real asynchronous sender.

### Host intervals

Each cell is a median in ms from a separate one-worker instrumented run. Dispatch and wait includes the native call, GPU work where applicable, synchronization and device timing readback. Outside update includes mutations, consumption, release and diagnostic logging. Finish combines player and NPC cleanup. Medians are independent.

| Scenario | Backend | Outside update | World | Prepare | Dispatch and wait | Publish | Finish | Total |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| Full | GPU before | 0.299 | 0.052 | 0.717 | 0.902 | 0.564 | 0.213 | 2.864 |
| Full | GPU after | 0.294 | 0.048 | 0.373 | 0.826 | 0.648 | 0.190 | 2.407 |
| Full | AVX2 after | 0.318 | 0.054 | 0.551 | 4.262 | 0.643 | 0.261 | 6.110 |
| Mixed | GPU before | 0.286 | 0.052 | 0.473 | 0.585 | 0.269 | 0.225 | 1.950 |
| Mixed | GPU after | 0.276 | 0.056 | 0.480 | 0.422 | 0.213 | 0.216 | 1.691 |
| Mixed | AVX2 after | 0.310 | 0.057 | 0.602 | 1.042 | 0.227 | 0.249 | 2.535 |
| Churn | GPU before | 0.375 | 0.051 | 0.980 | 0.861 | 1.082 | 0.294 | 3.688 |
| Churn | GPU after | 0.568 | 0.060 | 0.725 | 1.211 | 1.124 | 0.354 | 4.116 |
| Churn | AVX2 after | 0.644 | 0.072 | 0.915 | 6.463 | 1.248 | 0.446 | 9.822 |

[GPU before](update-benchmark/profile-before.csv) · [GPU after](update-benchmark/profile-after.csv) · [AVX2 after](update-benchmark/profile-simd.csv) · [Profile extractor](update-benchmark/profile.py)

### Vulkan timestamps

These are GPU intervals in ms **inside** dispatch and wait. The two packet dispatches may overlap, so the table combines them. GPU clocks varied between runs. The before and after measurements describe these runs, and individual kernel timing changes may include clock variation.

| Scenario | RSProt | Upload | Clear and apply | Zones | Both packet dispatches | Device median / p95 | IspcSharp joint median |
|---|---|---:|---:|---:|---:|---:|---:|
| Full | Before | 0.029 | 0.057 | 0.008 | 0.696 | 0.791 / 1.581 | 0.685 |
| Full | After | 0.028 | 0.046 | 0.007 | 0.641 | 0.723 / 0.754 | 0.685 |
| Mixed | Before | 0.022 | 0.017 | 0.007 | 0.469 | 0.516 / 0.519 | 0.464 |
| Mixed | After | 0.023 | 0.017 | 0.007 | 0.305 | 0.353 / 0.358 | 0.464 |
| Churn | Before | 0.025 | 0.051 | 0.012 | 0.637 | 0.723 / 0.760 | 0.600 |
| Churn | After | 0.028 | 0.094 | 0.020 | 0.847 | 0.989 / 1.025 | 0.600 |

The IspcSharp adapter uses dense indices, a fixed root world, a small set of masks and direct change logging in selected setters. Its Churn upload was about 283 kB. This fork uploaded 534 kB and also kept the server's observer state, supported sparse IDs and processed 2,000 world-entity streams. IspcSharp ran on JBR 25 with two forks and 192 warm-up ticks. RSProt used Corretto 21, one fork and 128 warm-up ticks. The published SIMD column in Resident.md is a CPU baseline. Its joint column includes GPU execution and host work. Comparing either with the device-only interval would overstate the gain.

### Earlier optimisations retained

1. Stage player fields, NPC changes and player bodies in smaller loops. Keep the direct input view for the lifetime of the scene. Check persistent NPC masks at import and on relevant changes. Keep the player tracking check on every tick because reconnects invalidate history between uploads.
2. Skip pooled buffer recycling for an empty world packet. Process the final removal normally when the last world disappears.
3. Write contiguous 16-byte validation headers. Store optional lists separately and skip writes and host reads of unchanged lists. Supported NVIDIA subgroups use ballots to assemble player bitmaps. The portable shader builds the same bitmaps in shared memory.
4. Keep membership and stationary bitmaps authoritative on the JVM. Expand ordered player indices only on a server read or a return to normal encoding. Skip appearance scans on unchanged rows without appearance updates.
5. Compute added and removed NPC slots with the device reverse lookup, copy changed lists in bulk and [merge observer deltas](protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/npcinfo/NpcObserverChanges.kt) across 64 consecutive viewers. A teleport that re-adds the same NPC leaves observer counts unchanged. Ordinary worker updates retain atomic read-modify-write operations.

## What the scenarios do

All runs use the same actor counts. Local visibility determines which actors each packet describes. A group of 256 players includes the viewer and 255 neighbours. Adaptive resizing can temporarily allow more neighbours.

| Scenario | Changes per tick | SIMD and GPU, observer ticks with complete packet assembly |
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
Kotlin setters → changed actor records → SIMD workers or one Vulkan submission
                                          ├─ retire transient state
                                          ├─ apply changes and order zones
                                          ├─ player visibility, history and packet
                                          └─ NPC selection, history and packet
                                     → join or fence → validate both frames
                                     → publish Netty views and mirror observer state
```

1. **Actor changes and spatial index.** [ResidentUpdates.kt](protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/ResidentUpdates.kt) compares player coordinates, priorities, view settings and build areas. NPC setters mark changed indices. Each changed player uses 64 bytes and each changed NPC 48 bytes, plus variable data. [Changes](update-native/resident/changes.comp) and [zones](update-native/resident/zones.comp) update device-local actors and compact zone vectors in insertion order. This preserves the order of NPCs that have the same priority, even if the GPU processes the changes out of order.
2. **Visibility and history.** [Players](update-native/resident/players.comp) retain high/low resolution, stationary flags and the last appearance version for every observer/target pair. [NPC selection](update-native/resident/select.glsl) searches 49 zones, tests footprints, ranks retained NPCs above new ones and preserves first-minimum replacement order. A workgroup builds its reverse lookup from up to 149 previous IDs. The GPU computes removals, additions and the next ordered list.
3. **Encoding and publication.** The change kernels produce movement codes and mask variants. The revision codecs supply variable appearance and facing bodies and opaque variants for additional masks. The GPU orders the mask fields, writes transformed values, combines player skip runs across lanes, aligns each of four passes and [packs NPC updates](update-native/resident/npcs.comp), including variable-width IDs and clocks. [The runtime](update-native/resident.h) submits both packet dispatches on one queue with one fence. Players use 256 lanes on supported NVIDIA hardware, NPCs use 128. The portable kernels use 128 lanes. Output headers identify which player bitmaps and NPC lists the JVM needs to read.

### Visibility, instances and masks

| Scenario | Joint ticks | Player-only ticks | Mean GPU upload per tick | Mean packet bytes per tick |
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

| Server feature | Execution in SIMD and GPU modes |
|---|---|
| Specific NPC visibility | Existing `setSpecific` and `clearSpecific` calls dirty the affected NPC. Kotlin intersects those bits with any explicit exclusions. The resident selector checks visibility before ranking. |
| Custom visibility expressed as exclusions | Pass [NpcVisibilityFilter](protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/npcinfo/NpcVisibilityFilter.kt) to `NpcInfoProtocol` as the filter. Both streams stay resident when the rest of the scene is eligible. |
| Arbitrary `NpcAvatarFilter.accept` callback | Publish player state first. Kotlin then invokes the original callback in the NPC protocol, in its original order. It may read freshly published player lists or other mutable server state. Both backends still handle eligible player rows and generic bit writes. |
| Active world entities | Kotlin resolves instance visibility and world centres. Both native paths use these for player packets. Kotlin still owns per-world NPC lists, coordinate transforms and packet streams. Full joint residency would require independent histories and output slots per viewer and visible world. |
| Additional masks | The desktop writer serializes up to six player variants and three NPC variants per changed actor. The native backend selects the correct variant, packs movement and appends mask bytes. This covers combinations including chat with capture disabled, global tint, freezes, transparency, exact movement, spot animations, headbars, non-ASCII speech, names, combat levels and NPC customisations. |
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
| `-Dnet.rsprot.updateBackend=simd` | Native CPU dispatch, with the existing RSProt worker configuration |
| `-Dnet.rsprot.updateBackend=gpu` | One Vulkan compute queue. Compatible discrete adapters are preferred. |

### Platforms and GPU lanes

| JVM target | SIMD path | GPU runtime |
|---|---|---|
| Windows x64 | SSE2, AVX2 or AVX-512 | System `vulkan-1.dll` and vendor driver |
| Linux x64 (glibc 2.28+) | SSE2, AVX2 or AVX-512 | System `libvulkan.so.1` and vendor driver |
| Linux ARM64 (glibc 2.28+) | NEON | System `libvulkan.so.1` and vendor driver |
| macOS 12+ Intel | SSE2, AVX2 or AVX-512 | Bundled [MoltenVK](https://github.com/KhronosGroup/MoltenVK/blob/main/Docs/MoltenVK_Runtime_UserGuide.md) over Metal |
| macOS 12+ Apple Silicon | NEON | Bundled MoltenVK over Metal |

`UpdateBackend.implementation` reports the active CPU kernel or Vulkan device. On x64 the runtime checks CPU features and OS support for saving the vector registers. The field writer uses AVX-512F when available. The rectangle comparison uses AVX-512BW, then AVX2, then SSE2. POPCNT is optional. CPU and SIMD modes do not load Vulkan. The table lists the JVM architectures packaged for native modes. Windows ARM64 and musl Linux have no bundled native binary.

**GPU subgroup width varies.** A workgroup contains many shader invocations, and the driver can execute it in several subgroups. [Device selection](update-native/resident.h) enables the fast shader only for NVIDIA with 32-lane subgroups, compute support for arithmetic, relative shuffle and ballot, and capacity for 256 invocations. That shader uses 256 invocations for players and 128 for NPCs. Other compatible GPUs use shared memory and barriers with 128 invocations for each. Set `RSPROT_PORTABLE=1` to exercise that path. Both need Vulkan 1.1 compute, at least 32 KiB of shared memory per workgroup and capacity for the scene buffers. The 32-bit membership masks in the packet headers are independent of hardware width.

### Building the Maven repository

RSProt uses Gradle's Maven publishing tasks. Keep the server's existing `net.rsprot:osrs-243-desktop` dependency. It pulls in `net.rsprot:protocol` transitively. The published protocol JAR contains all five JNI libraries, both MoltenVK builds and notices in `META-INF/rsprot/`. [The loader](protocol/src/main/kotlin/net/rsprot/protocol/update/NativeUpdateLibrary.kt) extracts the matching files to a private directory under `java.io.tmpdir` on first native use. This directory must allow shared libraries to load. A shaded JAR must preserve these resources. No separate JNI install, .NET runtime or IspcSharp dependency is required.

Download and unpack **rsprot-maven** from the [Actions workflow](.github/workflows/update-parity.yml) and point the server's Maven repository at the directory containing `net/`. Use the fork for the entire `net.rsprot` group because these artifacts retain the upstream version. To build that same repository locally, use a Linux host with JDK 21 on PATH and in `JAVA_HOME`, the JDK 11 Gradle toolchain, Python 3.12, `glslangValidator` and `spirv-val`. The [builder](update-native/build.py) verifies downloaded headers and MoltenVK archives by SHA-256 and validates all nine shader variants.

```bash
# From this checkout, using a Python environment with pip
python3 -m pip install ziglang==0.14.1
bash update-benchmark/install.sh
```

The script publishes revision 243 and its dependencies into `build/update-repository` without touching the regular local Maven cache. Normal `:protocol:publishToMavenLocal` and remote Maven publication also build the bundle by default. For the JAR alone, run `bash gradlew -PbundleUpdateNatives=true :protocol:jar`. A plain Kotlin build on a clean checkout needs no native tools. For an explicit CPU-only publication use `-PbundleUpdateNatives=false` or `RSPROT_BUNDLE_NATIVES=false bash update-benchmark/install.sh`.

Use the included init script to test OpenRune without changing the server. Replace the example paths as appropriate.

```bash
cd /mnt/SSD2/repos/OpenRune-Server
fork=/mnt/SSD2/repos/rsprot
bash gradlew --no-configuration-cache -I "$fork/update-benchmark/local.gradle" \
  -Drsprot.repo="$fork/build/update-repository" \
  -Dnet.rsprot.updateBackend=gpu run
```

For native development only, `python3 update-native/build.py` builds for the current host with a C++17 compiler and shader tools. Add `--simd-only` to skip Vulkan. Set `-Dnet.rsprot.nativeDirectory=/absolute/path/to/update-native/build` to select a loose library explicitly. The JVM's `java.library.path` remains a fallback if the JAR has no matching resource.

### Packaged JAR parity

The [workflow](.github/workflows/update-parity.yml) builds one Maven repository on Linux. A standalone [consumer](update-benchmark/consumer/build.gradle.kts) resolves the desktop module from that repository on each of the five targets. The [test driver](update-benchmark/packaged.py) checks the protocol JAR hash and entries, disallows loose JNI libraries and checks resident tick and GPU transfer counters. Each platform compares every captured packet byte and ordered observer list against [stock hashes](update-benchmark/every-tick.csv) for all eight scenarios at 2,000 players and 10,000 NPCs.

- Hosted jobs replay 232 ticks each for Kotlin, single-worker SIMD and four-worker SIMD. Linux runs portable shaders on Mesa Lavapipe. Windows and macOS use checksum-pinned [SwiftShader](https://github.com/google/swiftshader) for Vulkan. These software checks cover one eight-tick cycle per scenario (64 captures). Both Mac jobs also load the packaged MoltenVK library and resolve its Vulkan entry point.
- For physical GPU verification, manually run **Update JAR and byte parity** with a target such as `macos-arm64`. Register a trusted self-hosted runner with the `rsprot-gpu` and target labels. Both default and forced portable dispatch replay 232 captures. The hosted software checks cannot establish Metal or vendor driver performance.
- Local results for this change on Linux x64 matched stock for Kotlin, AVX2 with one and four workers, both RTX 3080 shader paths (232 each) and Lavapipe (64). The Windows x64 JDK running under Wine also matched all 232 SIMD captures. Native Windows, Mac, ARM and AVX-512 hardware runs are separate validation.

```bash
# After building or unpacking the Maven repository
bash gradlew -p update-benchmark/consumer prepareReplay
python3 update-benchmark/packaged.py linux-x64             # requires Mesa Lavapipe
python3 update-benchmark/packaged.py linux-x64 --hardware  # requires a physical GPU
```

### Compatibility and ownership changes

- An invalid selection, missing native library or unsupported device fails initialization. Native execution errors propagate. Parallel worker failures previously kept inside ignored futures now surface to the caller.
- Both resident backends return read-only packet views. Use normal Netty retain and release semantics. Never mutate payload bytes or reuse a released reference. Each mapped frame stays pinned until every outstanding send for that frame releases its reference. Two stalled resident frames disable resident publication until one is freed. Shared rows use a separate pair of frames. The mapped views bypass the ordinary packet recycler.
- Once a resident scene is created, the Vulkan buffers request **111.6 MiB device-local** and **422.3 MiB host-visible** memory in total, including the original shared and generic paths. The two pairs of mapped player/NPC frames account for 317.1 MiB. These sizes exclude driver overhead and JVM scratch space. Actual VRAM placement depends on the driver. Each protocol using the resident path also has a 16 MiB input buffer and a 17.17 MiB history import buffer.
- The SIMD scene reserves about 80.6 MiB of native actor and history arrays, plus zone storage and one 64 KiB reverse map per participating thread. Each leased output pair reserves 158.6 MiB of virtual address space, with a maximum of two pairs. Actual committed memory depends on which pages are touched.
- Native output ownership is checked by reference counts. Servers retaining an untracked raw NIO pointer after releasing the Netty buffer can observe overwritten data. The Kotlin backend returns conventional Netty packets.
- Install the full set of matching modules together. Recompile custom NPC resolution encoders against the new interface so they inherit its default opt-out. The custom writer template hook defaults to disabled. Rebuild the JNI library for the new resident frame format. Direct callers of `UpdateBatch.resident` must also supply the SIMD dispatch callback. The GPU entry point is now `residentV3`. The two bitmap masks in the row header require a matching native build.

## Validation and reproduction

Stock is unmodified `accd0e79f8cc1970fc0e886233563d0e665c87a5`. Linux x64, Ryzen 9 5900X, NVIDIA GeForce RTX 3080, Corretto 21.0.13.1. One JVM per scenario and mode, `-Xbatch -Xms2g -Xmx3g`. The single thread used CPU 4 and the four-worker pool used CPUs 4, 1, 2 and 3. Each timed run used 5 setup ticks, an 8-tick capture, 128 warm-up ticks, 64 measured ticks and another 8-tick capture. Short correctness runs used 8 warm-up and 8 measured ticks. p95 uses nearest rank. These single-fork measurements are directional. Kotlin Full with four workers rose from 10.041 to 10.256 ms at the median and from 11.611 to 13.063 ms at p95. Kotlin Mixed with one worker went from 3.058 to 3.229 ms at p95. The native paths improved their median and p95 in all three main workloads. The final performance runs for the modified backends ran sequentially without concurrent test or build jobs.

All 56 configurations matched the corresponding single-thread stock captures. The driver hashed length-prefixed packet contents, ordered player and NPC lists, world IDs and removals, radius and empty flags in both captures. It also compared aggregate output length for each of 1,624 measured ticks. The timed loop reads packet lengths only. These captures cover representative revision 243 masks and lifecycle changes. They cannot establish parity across every protocol, driver or live world.

The [untimed replay](update-benchmark/verify.py) also read and hashed every payload byte and ordered list for 232 ticks per backend. Kotlin and AVX2 with both one and four workers, plus single-thread Vulkan, matched the [stock digest for every tick](update-benchmark/every-tick.csv). A separate SIMD-only build with undefined-behaviour sanitization also matched all 232 digests. This separate replay uses eight warm-up ticks, then 64 ticks for each performance case and eight for each coverage case. It exercises a repeated eight-tick pattern.

The shared protocol tests and all 399 desktop info tests across revisions 221–243 passed. The mapped-packet test runs only in GPU mode. Revision 243 ran on Kotlin, AVX2 and the RTX 3080. Forcing the portable shared-memory shaders on that GPU also reproduced the eight stock traces. All eight resident shader binaries passed `spirv-val` for Vulkan 1.1. Other GPU vendors remain untested.

[ResidentUpdatesTest](protocol/osrs-243/osrs-243-desktop/src/test/kotlin/net/rsprot/protocol/game/outgoing/info/ResidentUpdatesTest.kt) compares the joint path with individual protocol calls. It covers sparse IDs up to player 2,047 and NPC 65,534, each NPC type and spawn-clock width, actor reuse, multi-tile visibility, crawl and run, cached facing and speeds, equipment changes interleaved with colour-only changes and model refreshes, overlapping speech and facing, retained buffers and recovery after overfilling a zone with 257 NPCs. It checks observer counts, registrations, specific visibility, high-index exclusions, promotion after suppressed speech and head-icon resets as well as bytes. The tests assert the expected resident ticks so a silent fallback cannot pass as resident coverage.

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

for backend in cpu simd; do
  python3 update-benchmark/verify.py build/update-benchmark "$backend" --workers 4 --output build/verify
done

# Keep diagnostic runs separate from the timed files.
mkdir -p build/profile
cp build/update-benchmark/{*.cp,*-stock-1.txt} build/profile/
RSPROT_PROFILE=1 python3 update-benchmark/run.py build/profile --modes gpu --cases full mixed churn \
  >build/profile/run.log 2>&1
python3 update-benchmark/profile.py build/profile/run.log build/profile --output build/profile/ticks.csv

RSPROT_PROFILE=1 python3 update-benchmark/run.py build/profile --modes simd --workers 1 --cases full mixed churn \
  >build/profile/simd.log 2>&1
python3 update-benchmark/profile.py build/profile/simd.log build/profile --backend simd --output build/profile/simd.csv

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
