package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.Unpooled
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatarExtendedInfo
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcInfoProtocol
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcObserverChanges
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerAvatarExtendedInfo
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerInfoProtocol
import net.rsprot.protocol.game.outgoing.info.worker.DefaultProtocolWorker
import net.rsprot.protocol.game.outgoing.info.worker.SingleThreadProtocolWorker
import net.rsprot.protocol.internal.RSProtFlags
import net.rsprot.protocol.internal.game.outgoing.info.CoordGrid
import net.rsprot.protocol.internal.game.outgoing.info.shared.extendedinfo.HitmarkList
import net.rsprot.protocol.update.UpdateBatch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable

/**
 * Revision 243 desktop scene. Device history is valid only across consecutive successful
 * updates of the same kind. On a joint import we seed both ordered lists, all four player
 * passes and each observer's appearance versions. Validate every row before publishing.
 */
internal class ResidentUpdates {
    private val profile = System.getenv("RSPROT_PROFILE") != null
    var ready: Long = 0
        private set
    var complete: Long = 0
        private set
    var playerStageNanos: Long = 0
        private set
    var npcStageNanos: Long = 0
        private set
    var playerPublishNanos: Long = 0
        private set
    var npcPublishNanos: Long = 0
        private set

    private val token = Any()
    private val playerToken = Any()
    private val worlds = IntArray(2048)
    private var visibilityRevision = 0L
    var playersOnly: Boolean = false
        private set
    private val input = ByteBuffer.allocateDirect(16 * 1024 * 1024).order(ByteOrder.nativeOrder())
    private val words = input.asIntBuffer()
    private val history by lazy { ByteBuffer.allocateDirect(2048 * (2048 + 150) * 4).order(ByteOrder.nativeOrder()) }
    private val observers = NpcObserverChanges()
    private val active = BooleanArray(2048)
    private val changedAppearances = LongArray(32)
    private val extra by lazy { IntArray(24 * (2048 + 65536)) }
    private val scratch by lazy { Unpooled.wrappedBuffer(ByteArray(40000)) }
    private val extendedNpc = BooleanArray(65536)
    private var extraWords = 0

    // Use the revision writer for infrequent combinations. The GPU selects the
    // correct variant and packs it into each row. A zero length means no mask.
    private fun appendVariant(limit: Int): Boolean {
        val length = scratch.readableBytes()
        if (length > limit || extraWords + 1 + (length + 3) / 4 > extra.size) return false
        extra[extraWords++] = length
        scratch.writeZero((-length) and 3)
        for (i in 0 until length step 4) extra[extraWords++] = scratch.getIntLE(i)
        return true
    }

    private fun playerVariants(
        ext: PlayerAvatarExtendedInfo,
        at: Int,
    ): Boolean {
        words.put(at + 3, words.get(at + 3) or Int.MIN_VALUE)
        words.put(at + 4, extraWords)
        return ext.stageVariants { mask, observer ->
            scratch.clear()
            // Promotion suppresses SAY after its presence bit was written.
            // The writer still has to emit the zero flag byte in that case.
            ext.writeTemplate(scratch, observer, mask)
            appendVariant(255)
        }
    }

    private fun npcVariants(ext: NpcAvatarExtendedInfo): Boolean =
        ext.stageVariants { mask ->
            scratch.clear()
            if (mask != 0) ext.writeTemplate(scratch, mask)
            appendVariant(112)
        }

    private val versions = IntArray(2048)
    private val view = IntArray(2048 * 8)
    private var nextPlayer = -1
    private var nextNpc = -1
    var playerCount = 0
        private set
    var uploadBytes = 0L
        private set

    fun update(
        players: PlayerInfoProtocol,
        npcs: NpcInfoProtocol,
        instances: Boolean,
    ): Boolean {
        if (RSProtFlags.captureChat || RSProtFlags.captureSay) return false
        playersOnly = instances || RSProtFlags.npcInfoPreferClosestNpcs ||
            (npcs.hasCustomFilter && npcs.visibilityFilter == null)
        if (!playersOnly && npcs.avatarRepository.changes == null) return false
        val reset = nextPlayer != PlayerInfoProtocol.cycleCount || nextNpc != NpcInfoProtocol.cycleCount
        val result =
            UpdateBatch.resident(
                if (playersOnly) playerToken else token,
                reset,
                input,
                dispatch = { render ->
                    val worker = players.worker
                    if (worker is SingleThreadProtocolWorker) {
                        render(1, 2048)
                    } else {
                        // Each worker owns a disjoint range of observer histories.
                        val jobs =
                            (1 until 2048 step 32).map { first ->
                                Callable { render(first, minOf(first + 32, 2048)) }
                            }
                        if (worker is DefaultProtocolWorker) {
                            worker.execute(jobs, playerCount)
                        } else {
                            worker.execute(jobs)
                        }
                    }
                },
                prepare = { fresh ->
                    val bytes = changes(players, npcs, fresh, instances)
                    if (profile) ready = System.nanoTime()
                    bytes
                },
                seed = {
                    val seed = history.asIntBuffer()
                    for (i in 1 until active.size) {
                        if (!active[i]) continue
                        checkNotNull(players.getPlayerInfo(i)).seedResident(seed)
                        if (!playersOnly) checkNotNull(npcs.getOrNull(i)).seedResident(seed)
                    }
                    history
                },
            ) { playerRows, npcRows ->
                if (profile) complete = System.nanoTime()
                for (i in 1 until active.size) {
                    if (!active[i]) continue
                    if (!playerRows.valid(i, 2047)) return@resident false
                    if (!playersOnly && !npcRows.valid(i, 149)) return@resident false
                }
                val validated = if (profile) System.nanoTime() else 0L
                for (i in 1 until active.size) {
                    if (!active[i]) continue
                    val player = checkNotNull(players.getPlayerInfo(i))
                    players.syncResident(i, player, worlds[i])
                    player.publishResident(playerRows, versions, changedAppearances)
                }
                val published = if (profile) System.nanoTime() else 0L
                if (!playersOnly) {
                    for (i in 1 until active.size) {
                        if (i and 63 == 0) observers.flush(npcs.avatarRepository, (i ushr 6) - 1)
                        if (active[i]) checkNotNull(npcs.getOrNull(i)).publishResident(npcRows, observers)
                    }
                    observers.flush(npcs.avatarRepository, 31)
                }
                if (profile) {
                    playerPublishNanos = published - validated
                    npcPublishNanos = System.nanoTime() - published
                }
                true
            }
        if (result) {
            nextPlayer = PlayerInfoProtocol.cycleCount + 1
            nextNpc = NpcInfoProtocol.cycleCount + 1
        }
        return result
    }

    // A final record retires the previous tick's transient mask or movement.
    // Quiet players whose view has not changed then need no transfer.
    private fun unchanged(
        index: Int,
        at: Int,
        fresh: Boolean,
        transient: Boolean,
    ): Boolean {
        val base = index * 8
        var same = !fresh && !transient && view[base] == 0
        view[base] = if (transient) 1 else 0
        for (i in 1..7) {
            val offset =
                when (i) {
                    1, 2 -> i + 1
                    7 -> 15
                    else -> i + 5
                }
            val value = words.get(at + offset)
            if (view[base + i] != value) same = false
            view[base + i] = value
        }
        return same
    }

    private fun CoordGrid.encode(): Int = x or (z shl 14) or (level shl 28)

    private fun say(text: String?): Int {
        if (text.isNullOrEmpty() || text.length > 80) return -1
        if (text.length == 2 && text[0].code in 1..127 && text[1].code in 1..127) {
            return text[0].code or (text[1].code shl 8)
        }
        if (extraWords + 20 > extra.size) return -1
        val offset = extraWords
        var packed = 0
        for (i in text.indices) {
            val byte = text[i].code
            if (byte !in 1..127) return -1
            packed = packed or (byte shl (i * 8))
            if (i and 3 == 3 || i == text.lastIndex) {
                extra[extraWords++] = packed
                packed = 0
            }
        }
        return offset or (text.length shl 24)
    }

    private fun damage(hits: HitmarkList): Int {
        val hit = hits.elements.singleOrNull() ?: return -1
        if (hit.sourceIndex >= 65536 || hit.selfType.toInt() > 127 || hit.otherType.toInt() > 127 ||
            hit.value.toInt() > 127 || hit.delay.toInt() != 0 || hit.limit.toInt() != 4
        ) {
            return -1
        }
        return (hit.selfType.toInt() shl 8) or (hit.otherType.toInt() shl 16) or (hit.value.toInt() shl 24)
    }

    // The two counts precede 16-word players and 12-word changed NPCs. Opaque
    // speech, face and appearance data follow the records, once per changed actor.
    private fun changes(
        players: PlayerInfoProtocol,
        npcs: NpcInfoProtocol,
        fresh: Boolean,
        instances: Boolean,
    ): Int {
        val start = if (profile) System.nanoTime() else 0L
        extraWords = 0
        changedAppearances.fill(0L)
        var at = 2
        playerCount = 0
        for (i in 1 until active.size) {
            val player = players.getPlayerInfo(i)
            val observer = npcs.getOrNull(i)
            if (player == null) {
                if (observer != null || (!fresh && active[i]) ||
                    players.getLowResolutionPosition(i).packed != 0
                ) {
                    return 0
                }
                active[i] = false
                continue
            }
            if (observer == null || (!fresh && !active[i]) || !player.residentView(words, at)) return 0
            val avatar = player.avatar
            worlds[i] = if (instances) player.resolveWorldEntityIndex() else 0
            val reset = if (playersOnly) 0 else observer.residentView(avatar.currentCoord)
            val ext = avatar.extendedInfo
            if (reset < 0 || !ext.acceptsResident()) return 0
            active[i] = true
            words.put(at, i)
            words.put(at + 2, avatar.currentCoord.encode())
            words.put(at + 7, avatar.lastCoord.encode())
            words.put(at + 15, reset)
            playerCount++
            if (unchanged(
                    i,
                    at,
                    fresh,
                    worlds[i] != 0 || ext.flags != 0 || avatar.lastCoord != avatar.currentCoord,
                )
            ) {
                continue
            }
            if (worlds[i] != 0) {
                // Only non-root targets need a visibility bitmap. The viewer uses
                // its world's centre when checking distance to a root target.
                if (extraWords + 65 > extra.size) return 0
                words.put(at + 15, Int.MIN_VALUE or extraWords)
                extra[extraWords++] = player.residentOrigin().encode()
                extra.fill(0, extraWords, extraWords + 64)
                for (viewer in 1 until active.size) {
                    val source = players.getPlayerInfo(viewer) ?: continue
                    if (!source.seesInstance(avatar.currentCoord, worlds[i])) continue
                    val slot = extraWords + (viewer ushr 5)
                    extra[slot] = extra[slot] or (1 shl viewer)
                }
                extraWords += 64
            }
            var flags = if (ext.flags and PlayerAvatarExtendedInfo.APPEARANCE != 0) 16 else 0
            if (flags != 0) {
                changedAppearances[i ushr 6] = changedAppearances[i ushr 6] or (1L shl i)
            }
            val compact = if (ext.compactMask()) playerMask(ext, at, flags) else -1
            if (compact < 0) {
                if (!playerVariants(ext, at)) return 0
            } else {
                flags = compact
            }
            words.put(at + 1, flags)
            at += 16
        }
        if (playerCount < 64) return 0
        val playerRecords = (at - 2) / 16
        words.put(0, playerRecords)
        val records = if (profile) System.nanoTime() else 0L
        if (playersOnly) {
            words.put(1, Int.MIN_VALUE)
        } else {
            at = stageNpcs(npcs, fresh, at)
            if (profile) npcStageNanos = System.nanoTime() - records
            if (at == 0) return 0
        }
        if (extraWords != 0) {
            words.position(at).put(extra, 0, extraWords).clear()
            at += extraWords
        }
        val bodies = if (profile) System.nanoTime() else 0L
        at = stagePlayerBodies(players, playerRecords, at, fresh)
        if (profile) playerStageNanos = (records - start) + (System.nanoTime() - bodies)
        if (at == 0) return 0
        input.clear()
        uploadBytes = at * 4L +
            if (!fresh) {
                0
            } else if (playersOnly) {
                2048 * 2048 * 4
            } else {
                history.capacity()
            }
        return at * 4
    }

    private fun playerMask(
        ext: PlayerAvatarExtendedInfo,
        at: Int,
        initial: Int,
    ): Int {
        val blocks = ext.blocks
        var flags = initial
        if (ext.flags and PlayerAvatarExtendedInfo.MOVE_SPEED != 0) {
            flags = flags or 1 or ((blocks.moveSpeed.value and 255) shl 8)
        } else if (blocks.moveSpeed.isPrecomputed(OldSchoolClientType.DESKTOP)) {
            flags = flags or 4 or ((blocks.moveSpeed.value and 255) shl 8)
        }
        if (ext.flags and PlayerAvatarExtendedInfo.TEMP_MOVE_SPEED != 0) {
            flags = flags or 2 or ((blocks.temporaryMoveSpeed.value and 255) shl 16)
        }
        if (ext.flags and PlayerAvatarExtendedInfo.SEQUENCE != 0) {
            flags = flags or 32
            words.put(at + 4, blocks.sequence.id.toInt() or (blocks.sequence.delay.toInt() shl 16))
        }
        if (ext.flags and PlayerAvatarExtendedInfo.SAY != 0) {
            val text = say(blocks.say.text)
            if (text < 0) return -1
            flags = flags or 64
            words.put(at + 5, text)
        }
        if (ext.flags and PlayerAvatarExtendedInfo.HITMARKS != 0) {
            val hit = damage(blocks.hitmarkList)
            if (hit < 0) return -1
            flags = flags or 128
            words.put(at + 6, hit)
        }
        return flags
    }

    private fun stageNpcs(
        npcs: NpcInfoProtocol,
        fresh: Boolean,
        offset: Int,
    ): Int {
        var at = offset
        val changes = checkNotNull(npcs.avatarRepository.changes)
        val visibility = npcs.visibilityFilter
        if (!fresh) visibility?.markChanges(visibilityRevision, changes)
        visibilityRevision = visibility?.revision ?: 0L
        var changed = 0
        var cursor = if (fresh) 0 else changes.dirty.nextSetBit(0)
        while (cursor in changes.arrivals.indices) {
            val i = cursor
            cursor = if (fresh) i + 1 else changes.dirty.nextSetBit(i + 1)
            val npc = npcs.avatarRepository.getOrNull(i)
            if (npc == null) {
                if (fresh) continue
                // A deletion only needs the index and the sign bit of the movement word.
                words.put(at, i)
                words.put(at + 8, Int.MIN_VALUE)
                at += 12
                changed++
                continue
            }
            val allocated = npc.details.allocateCycle == NpcInfoProtocol.cycleCount
            val d = npc.details
            val ext = npc.extendedInfo
            if (i == 65535 || d.currentCoord.invalid() || d.id !in 0..0xFFFFFF ||
                d.priorityBitcode and 1 == 0 || npc.size !in 1..255 ||
                d.renderDistance !in 0..255 || !ext.acceptsResident()
            ) {
                return 0
            }
            val arrival = changes.arrivals[i]
            val definition = (d.id shl 8) or (d.direction and 7)
            val size = if (d.inaccessible) 0 else npc.size
            words.put(at, i)
            words.put(at + 2, d.currentCoord.encode())
            words.put(at + 3, definition)
            val compact = ext.compactMask()
            if (fresh || allocated || !compact) {
                extendedNpc[i] = ext.persistentMask() and NpcAvatarExtendedInfo.FACE.inv() != 0
            }
            var flags = if (compact && !extendedNpc[i]) npcMask(ext, at) else -1
            if (flags < 0) {
                flags = 2 or (extraWords shl 8)
                if (!npcVariants(ext)) return 0
            }
            words.put(at + 1, flags)
            val hidden = visibility?.exclusions(i)
            var distance = d.renderDistance
            if (d.specific || hidden != null) {
                if (extraWords + 64 > extra.size) return 0
                distance = distance or ((extraWords + 1) shl 8)
                for (word in 0 until 32) {
                    var mask = (hidden?.get(word) ?: 0L).inv()
                    if (d.specific) {
                        var allowed = 0L
                        for (bit in 0 until 64) {
                            val viewer = word * 64 + bit
                            if (!active[viewer]) continue
                            val row = checkNotNull(npcs.getOrNull(viewer)).specificVisible
                            if (row[i ushr 6] and (1L shl i) != 0L) allowed = allowed or (1L shl bit)
                        }
                        mask = mask and allowed
                    }
                    extra[extraWords++] = mask.toInt()
                    extra[extraWords++] = (mask ushr 32).toInt()
                }
            }
            words.put(at + 7, distance)
            val movement = d.movementType or ((d.firstStep and 7) shl 11) or ((d.secondStep and 7) shl 8)
            words.put(at + 8, if (allocated) movement or (1 shl 30) else movement)
            words.put(at + 9, arrival.toInt())
            words.put(at + 10, d.spawnCycle)
            words.put(at + 11, size or ((arrival ushr 32).toInt() shl 8))
            at += 12
            changed++
        }
        words.put(1, changed)
        return at
    }

    private fun npcMask(
        ext: NpcAvatarExtendedInfo,
        at: Int,
    ): Int {
        val blocks = ext.blocks
        var flags = 0
        if (ext.flags and NpcAvatarExtendedInfo.SEQUENCE != 0) {
            flags = flags or 32
            words.put(at + 4, blocks.sequence.id.toInt() or (blocks.sequence.delay.toInt() shl 16))
        }
        if (ext.flags and NpcAvatarExtendedInfo.SAY != 0) {
            val text = say(blocks.say.text)
            if (text < 0) return -1
            flags = flags or 64
            words.put(at + 5, text)
        }
        if (ext.flags and NpcAvatarExtendedInfo.HITMARKS != 0) {
            val hit = damage(blocks.hitmarkList)
            if (hit < 0) return -1
            flags = flags or 128
            words.put(at + 6, hit)
        }
        val facing = ext.flags and NpcAvatarExtendedInfo.FACE != 0
        val persistent = blocks.face.hasPersistentTarget()
        if (facing || persistent) {
            val face = ext.residentFace() ?: return -1
            val length = face.readableBytes()
            if (length !in 1..9 || extraWords + 4 > extra.size) return -1
            flags = flags or (extraWords shl 8)
            if (facing) flags = flags or 8
            if (persistent) flags = flags or 1
            extra[extraWords++] = length
            for (byte in 0 until length step 4) {
                var packed = 0
                for (j in 0 until minOf(length - byte, 4)) {
                    val value = face.getUnsignedByte(face.readerIndex() + byte + j).toInt()
                    packed = packed or (value shl (8 * j))
                }
                extra[extraWords++] = packed
            }
        }
        return flags
    }

    private fun stagePlayerBodies(
        players: PlayerInfoProtocol,
        playerRecords: Int,
        offset: Int,
        fresh: Boolean,
    ): Int {
        var at = offset
        for (record in 0 until playerRecords) {
            val pos = 2 + record * 16
            val i = words.get(pos)
            val ext = checkNotNull(players.getPlayerInfo(i)).avatar.extendedInfo
            if (words.get(pos + 3) >= 0) ext.cacheResidentBlocks()
            val cached = ext.blocks.appearance.isPrecomputed(OldSchoolClientType.DESKTOP)
            val dirty = words.get(pos + 1) and 16 != 0
            val version = if (dirty || cached) ext.lastAppearanceChangeCycle else -1
            if (version !in -1..0x3FFFFFFE) return 0
            versions[i] = version
            words.put(pos + 12, version + 1)
            words.put(pos + 14, 0)
            val facing = ext.flags and PlayerAvatarExtendedInfo.FACE != 0
            val face = ext.blocks.face.getBuffer(OldSchoolClientType.DESKTOP)
            if (face != null) {
                val length = face.readableBytes()
                if (length !in 1..9) return 0
                var flags = words.get(pos + 1) or (1 shl 24)
                if (facing) flags = flags or 8
                if (ext.blocks.face.hasPersistentTarget()) flags = flags or (1 shl 25)
                if (fresh || facing) {
                    flags = flags or (length shl 26)
                    input.clear().position(at * 4).limit(at * 4 + length)
                    face.getBytes(face.readerIndex(), input)
                    at += (length + 3) ushr 2
                }
                words.put(pos + 1, flags)
            } else if (facing) {
                return 0
            }
            words.put(pos + 13, at)
            if (!dirty && (!fresh || !cached)) continue
            val body = ext.residentAppearance() ?: return 0
            val bytes = body.readableBytes()
            if (bytes !in 1..144) return 0
            words.put(pos + 14, bytes)
            input.clear().position(at * 4).limit(at * 4 + bytes)
            body.getBytes(body.readerIndex(), input)
            at += (bytes + 3) ushr 2
        }
        return at
    }
}
