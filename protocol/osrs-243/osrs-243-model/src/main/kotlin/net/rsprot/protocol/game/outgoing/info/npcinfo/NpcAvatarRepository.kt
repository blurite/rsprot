package net.rsprot.protocol.game.outgoing.info.npcinfo

import io.netty.buffer.ByteBufAllocator
import net.rsprot.compression.provider.HuffmanCodecProvider
import net.rsprot.protocol.game.outgoing.info.AvatarPriority
import net.rsprot.protocol.game.outgoing.info.filter.ExtendedInfoFilter
import net.rsprot.protocol.game.outgoing.info.util.SoftReferencePool
import net.rsprot.protocol.internal.RSProtFlags
import net.rsprot.protocol.internal.game.outgoing.info.CoordGrid
import net.rsprot.protocol.internal.game.outgoing.info.npcinfo.NpcAvatarDetails
import net.rsprot.protocol.internal.game.outgoing.info.util.ZoneIndexStorage
import net.rsprot.protocol.update.UpdateBackend
import java.util.BitSet

/** Setters on the communication thread coalesce repeated changes to one record per index. */
internal class NpcChanges {
    val dirty = BitSet(NpcAvatarRepository.AVATAR_CAPACITY)
    val arrivals = LongArray(NpcAvatarRepository.AVATAR_CAPACITY)
    var populationChanged = false
    private var sequence = 0L

    fun allocate(
        index: Int,
        info: NpcAvatarExtendedInfo,
    ) {
        info.residentIndex = index
        info.changes = this
        populationChanged = true
        enterZone(index)
    }

    fun enterZone(index: Int) {
        arrivals[index] = ++sequence
        dirty.set(index)
    }

    fun clear() {
        dirty.clear()
        populationChanged = false
    }
}

/**
 * The NPC avatar repository is a class responsible for keeping track of all the avatars
 * in the game, as well as allocating/re-using new instances if needed.
 * @property allocator the byte buffer allocator used to pre-compute bitcodes for an avatar.
 * @property extendedInfoFilter the filter used to determine whether the given NPC can still
 * have extended info blocks written to it, or if we have to utilize a fall-back and tell
 * the client that despite extended info having been flagged, we cannot write it (by writing
 * the flag itself as a zero, so the client reads no further information).
 * @property extendedInfoWriter the client-specific extended info writers for NPC information.
 * @property huffmanCodec the huffman codec is used to compress chat extended info.
 * While NPCs do not currently have any such extended info blocks, the interface requires
 * it be passed in, so we must still provide it.
 * @property zoneIndexStorage the zone index storage responsible for tracking all the NPCs
 * based on the zones in which they lie.
 * @property npcInfoProtocolSupplier a supplier for the npc info protocol. This is a cheap hack
 * to get around a circular dependency issue without rewriting a great deal of code.
 */
internal class NpcAvatarRepository(
    private val allocator: ByteBufAllocator,
    private val extendedInfoFilter: ExtendedInfoFilter,
    private val extendedInfoWriter: List<NpcAvatarExtendedInfoWriter>,
    private val huffmanCodec: HuffmanCodecProvider,
    private val zoneIndexStorage: ZoneIndexStorage,
    private val npcInfoProtocolSupplier: DeferredNpcInfoProtocolSupplier,
) {
    /**
     * The array of npc avatars that currently exist in the game.
     */
    private val elements: Array<NpcAvatar?> = arrayOfNulls(AVATAR_CAPACITY)
    val changes = if (UpdateBackend.selected == UpdateBackend.GPU) NpcChanges() else null

    /**
     * A soft-reference pool of avatars that are no longer in use.
     * If the server requires the memory, these references will be freed up, but this is
     * only as a last resort. Other than that, these instances should remain available
     * for a long period of time - rightfully so as extended info blocks primarily
     * are the heavy part.
     */
    private val pool: SoftReferencePool<NpcAvatar> =
        SoftReferencePool(if (RSProtFlags.infoPooling) AVATAR_CAPACITY else 0)

    /**
     * Gets a npc avatar at the provided index, or null if it doesn't exist yet.
     * @param idx the index of the avatar to obtain
     * @return the npc avatar, or null if it doesn't exist
     * @throws ArrayIndexOutOfBoundsException if the [idx] is below 0, or >= [AVATAR_CAPACITY]
     */
    fun getOrNull(idx: Int): NpcAvatar? = elements[idx]

    /**
     * Gets an older avatar, or makes a new one depending on the circumstances.
     * If using an older one, this function is responsible for sanitizing the older avatar
     * so that it is equal to a new instance.
     *
     * Npc direction table:
     * ```
     * | Id | Client Angle |  Direction |
     * |:--:|:------------:|:----------:|
     * |  0 |      768     | North-West |
     * |  1 |     1024     |    North   |
     * |  2 |     1280     | North-East |
     * |  3 |      512     |    West    |
     * |  4 |     1536     |    East    |
     * |  5 |      256     | South-West |
     * |  6 |       0      |    South   |
     * |  7 |     1792     | South-East |
     * ```
     *
     * @param index the index of the npc in the world
     * @param id the id of the npc in the world, limited to range of 0..16383
     * @param level the height level of the npc
     * @param x the absolute x coordinate of the npc
     * @param z the absolute z coordinate of the npc
     * @param spawnCycle the game cycle on which the npc spawned into the world;
     * for static NPCs, this would always be zero. This is only used by the C++ clients.
     * @param direction the direction that the npc will face on spawn (see table above)
     * @param priority the priority group a NPC belongs into. See [NpcInfo.setPriorityCaps] for greater
     * documentation.
     * @param specific if true, the NPC will only render to players that have explicitly marked this
     * NPC's index as specific-visible, anyone else will be unable to see it. If it's false, anyone can
     * see the NPC regardless.
     * @param renderDistance the distance from which the NPC will render by default.
     * Note that for larger distances, the search radius in zones must also be increased
     * to allow it to even find the NPC. The actual distance to compare ends up being
     * max(npc.renderDistance, npcinfo.renderDistance) - picking the highest of the two,
     * while still constraining it to the zone search range.
     * @param size the side length of the NPC's footprint in tiles.
     * @return a npc avatar with the above provided details.
     */
    fun getOrAlloc(
        index: Int,
        id: Int,
        level: Int,
        x: Int,
        z: Int,
        spawnCycle: Int = 0,
        direction: Int = 0,
        priority: AvatarPriority = AvatarPriority.NORMAL,
        specific: Boolean = false,
        renderDistance: Int = 15,
        size: Int = 1,
    ): NpcAvatar {
        val old = this.elements[index]
        require(old == null) {
            "NPC Avatar with index $index is already allocated: $old"
        }
        val existing = pool.poll()
        if (existing != null) {
            existing.resetObservers()
            val details = existing.details
            resetTransientDetails(details)
            details.index = index
            details.id = id
            details.currentCoord = CoordGrid(level, x, z)
            details.spawnCycle = spawnCycle
            details.direction = direction
            details.allocateCycle = NpcInfoProtocol.cycleCount
            details.priorityBitcode = priority.bitcode
            details.specific = specific
            details.renderDistance = renderDistance
            existing.size = size
            zoneIndexStorage.add(index, details.currentCoord)
            changes?.allocate(index, existing.extendedInfo)
            elements[index] = existing
            return existing
        }
        val extendedInfo =
            NpcAvatarExtendedInfo(
                index,
                extendedInfoFilter,
                extendedInfoWriter,
                allocator,
                huffmanCodec,
            )
        val avatar =
            NpcAvatar(
                index,
                id,
                level,
                x,
                z,
                spawnCycle,
                direction,
                priority,
                specific,
                NpcInfoProtocol.cycleCount,
                renderDistance,
                size,
                extendedInfo,
                zoneIndexStorage,
            )
        zoneIndexStorage.add(index, avatar.details.currentCoord)
        changes?.allocate(index, extendedInfo)
        elements[index] = avatar
        return avatar
    }

    /**
     * Releases avatar back into the pool for it to be used later in the future, if possible.
     * @param avatar the avatar to release.
     */
    fun release(avatar: NpcAvatar) {
        val index = avatar.details.index
        // Ensure the avatars share the same reference!
        require(this.elements[index] === avatar) {
            "Attempting to release an invalid NPC avatar: $avatar, ${this.elements[index]}"
        }
        if (avatar.details.specific) {
            val protocol = npcInfoProtocolSupplier.get()
            for (i in 0..<NpcInfoProtocol.PROTOCOL_CAPACITY) {
                val info = protocol.getOrNull(i) ?: continue
                info.unsetSpecific(index)
            }
        }
        zoneIndexStorage.remove(index, avatar.details.currentCoord)
        changes?.populationChanged = true
        this.elements[index] = null
        avatar.extendedInfo.reset()
        pool.push(avatar)
    }

    /**
     * Resets all the transient properties with the default values.
     * @param details the npc avatar details class holding all the properties of a NPC.
     */
    private fun resetTransientDetails(details: NpcAvatarDetails) {
        details.stepCount = 0
        details.firstStep = -1
        details.secondStep = -1
        details.movementType = 0
        details.inaccessible = false
    }

    internal companion object {
        internal const val AVATAR_CAPACITY = 65536
    }
}
