# Revision 243 desktop scene

[ResidentUpdates.kt](../../protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/ResidentUpdates.kt) builds the change log. [resident.h](../resident.h) owns the device buffers and dispatch order. The [CPU SIMD scene](../simd_scene.h) consumes the same records and emits the same frame layout. Both compile [actors.glsl](actors.glsl) for movement, cache control and mask variants. All offsets below count 32-bit words on a little-endian host. The kernels and workgroup scans are adapted from the [IspcSharp experiment](https://github.com/JayArrowz/IspcSharp/tree/eefdf81fd7d99ec4ec2604fd11e422aef0ae3ce7/benchmarks/Rsprot/native/Shaders) under the [MIT license](../../update-benchmark/LICENSE-IspcSharp).

## Workgroups and hardware subgroups

[The dispatcher](../resident.h) checks the device before enabling `ISPC_FULL32`. This variant requires NVIDIA, 32-lane compute subgroups with arithmetic, relative shuffle and ballot, and room for a 256-invocation player workgroup. NPC workgroups use 128 invocations. The [portable scan](Workgroup.glsl) indexes 128 invocations with `gl_LocalInvocationID.x` and synchronizes shared memory across the whole workgroup. It makes no assumption about the device's subgroup width. Force it with `RSPROT_PORTABLE=1` for [parity checks](../../BENCHMARKS.md#packaged-jar-parity).

A 32-bit change mask covers 32 groups of 64 player slots. Its layout is fixed across CPUs and GPUs.

## Change log

Words 0 and 1 give the number of **records** for players and NPCs, respectively. Word 1 equal to `0x80000000` selects a player-only submission with zero NPC records. Imports use a separate owner token for each mode. Only an import includes every live actor. Otherwise a quiet player sends a final change to clear its previous movement or mask, then nothing until the view or actor changes. The clear pass retires NPC transients. A tick with no changes still produces packets.

| Word | Player, stride 16 | NPC, stride 12 |
|---|---|---|
| 0 | Index 1–2047 | Index 0–65534 |
| 1 | Mask and cache control | Mask and face offset |
| 2 | Current X, Z, level in 14, 14, 2 bits | Same |
| 3 | Visibility priority in the low byte, private override in bits 8–18, writer variants in bit 31 | Direction in the low byte, 24-bit type above |
| 4 | Sequence ID and delay, 16 bits each, or offset to six writer variants | Sequence ID and delay |
| 5 | Speech | Speech |
| 6 | Unused byte, self type, other type, value | Same |
| 7 | Prior coordinate for imports | Render distance in the low byte, optional visibility offset plus one above |
| 8 | Inclusive build-area minimum X and Z | Movement type, second step at bit 8, first at bit 11, new allocation at bit 30 and removal at bit 31 |
| 9 | Inclusive build-area maximum X and Z | Low 32 bits of zone arrival sequence |
| 10 | Predicted adaptive range | Spawn clock |
| 11 | Preferred range | Footprint size, then 24 more arrival bits. Zero size hides the NPC |
| 12 | Appearance change cycle plus one, zero if uncached | |
| 13 | Absolute offset of appearance, just past any new facing body | |
| 14 | Appearance length including its transformed length byte | |
| 15 | Reset prior NPC membership in bit 0, NPC view distance above. Bit 31 switches to an instance record offset | |

A removal needs only words 0 and 8. A release followed by allocation at the same index produces a single replacement record. Its old observer membership expires even if the new NPC occupies the same ordered slot. Re-entering the same zone moves an NPC to the end of the arrival order. These controls require the V4 native entry points. Rebuild the native library with the matching Kotlin module.

Both record arrays precede the variable data. Two ASCII characters fit inline in word 5. Other strings use a length in the upper byte and an offset from the end of the record arrays in the lower 24 bits. NPC facing data uses that same origin, starting with a length word. Player facing and appearance bodies come last. Variable data is padded to whole words.

The low byte of word 1 uses bits 3–7 for facing, appearance, sequence, speech and a hit. For players, bits 0–2 mean changed speed, temporary speed and cached speed. The next two bytes hold the speeds. Bits 24 and 25 indicate cached and persistent facing, followed by the length of a new face body. For NPCs bit 0 marks persistent facing and bits 8–31 hold the face offset. NPC bit 1 replaces the face offset with an offset to three writer variants. These are internal controls. The desktop wire flags are generated in [changes.comp](changes.comp).

## Variable data

All offsets in this section are relative to the first word after the two record arrays.

- An opaque variant starts with the length in bytes, then little-endian words containing the complete desktop mask. Length zero omits the mask. Suppressing speech for a newly visible player can instead require a **one-byte zero flag** because the presence bit is already set. Player variants are current, new, returning, new with stale appearance, self and returning with stale appearance. NPC variants are current, promotion and persistent. The native scene stores the bodies in actor slots and selects one for each viewer.
- The NPC visibility offset points to 64 words of allowed viewer bits. Word `i / 32`, bit `i % 32` corresponds to player `i`. Kotlin intersects specific visibility with explicit filter exclusions. Without either, the offset field is zero. An instance record for a player starts with the packed centre of its world and the same 64-word viewer layout for that target. The player shader uses the centre for root targets. Kotlin handles per-instance NPC packets.
- The front end rejects variants over 255 bytes for players and 112 bytes for NPCs. An arena overflow, an observer-specific mask with more variants, or a custom writer without desktop support leaves publication to the regular encoder.

## State and publication

- Each player has 24 words of device state followed in a separate region by 448 mask words. Six 64-word slots hold current, promotion, returning, stale, self and returning-stale variants. The remaining 64 words cache the two variable bodies. A separate 65-word slot holds instance data. Three arrays of 2,048 words mirror packed coordinates and visibility, movement widths and flags, and appearance versions for coalesced classification. A descriptor packs a byte length into the top byte and a source word offset into the low 24 bits.
- Each NPC has 12 state words and 64 mask words. The second mask variant includes cached facing for new observers. The final slot at word 60 stores the persistent facing-only variant used after transient masks expire. The device also reserves 28 words per NPC for other persistent masks and 64 words for visibility. The GPU keeps the 32,768-slot zone table after the mask and visibility arrays so persistent mask offsets fit in 24 bits. Key zero ends a lookup. Key -1 marks an emptied cell that can be reused after checking the rest of the probe chain for the same key. New entries are ranked by arrival sequence to preserve server insertion order.
- Each player history entry stores previous membership and stationary state in its low two bits, with the observed appearance version above. Each NPC history row stores a count and up to 149 ordered IDs. The reverse lookup exists only in shared memory during the dispatch.
- Each output frame starts with 2,048 four-word headers. Words 0 and 1 hold length and count. For player rows, words 2 and 3 are 32-bit masks indicating which 64-player groups need membership or appearance updates and which need stationary updates. For NPC rows, word 2 marks a changed list. A separate region of 2,048 rows with a 128-word stride follows. Player bits at words 0 and 64 describe membership and stationary state respectively. Read each 64-bit word only when its corresponding header bit is set. Unchanged data may be stale. NPC rows contain ordered 16-bit IDs at word 0, removed old slots at word 80 and added new slots at word 86. A zero change flag leaves the prior list intact. Payloads start at byte `2048 * 528` and have a 40,064-byte stride.
- On the host, player indices are expanded from the mirrored bitmaps only for readers and ordinary encoding. [NpcObserverChanges](../../protocol/osrs-243/osrs-243-model/src/main/kotlin/net/rsprot/protocol/game/outgoing/info/npcinfo/NpcObserverChanges.kt) merges additions and removals for a word of 64 viewers before publishing to each affected NPC. This requires a single writer after worker completion.
- The host checks all submitted frames before transferring a reference to any Netty reader. A rejected dispatch invalidates the device histories. The following eligible tick imports the authoritative JVM histories and initializes the scene again. Retained sends independently pin the output frames.

## Profiling

Set `RSPROT_PROFILE=1` for the separate [profiling run](../../BENCHMARKS.md#profiling-the-update). The native path uses the selected compute queue's valid timestamp bits and the physical device timestamp period. The first stamp is at the top of the pipe, with subsequent stamps at the bottom. Player and NPC dispatches are independent, so their intervals can overlap work in flight. The Kotlin host clock includes query readback and diagnostic logging in the submission interval. Leave the variable unset for headline timings.

## Extending mask support

Keep the general encoder enabled until tests cover all observer-dependent cases. Update the eligibility predicate and record writer together with the shared actor encoder. Test both SIMD and Vulkan. Check wire order, transformed fields, registration effects, newly visible variants and the maximum descriptor length. Preserve the default filter's byte budget. Add a case to `ResidentUpdatesTest` that changes the mask, leaves and re-enters view, falls back to the regular writer, then imports the state again. Assert the path counter as well as the bytes and ordered lists. Repeat with `RSPROT_PORTABLE=1`.
