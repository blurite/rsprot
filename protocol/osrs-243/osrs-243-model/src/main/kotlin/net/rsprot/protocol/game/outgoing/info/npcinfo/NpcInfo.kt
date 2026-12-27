@file:Suppress("DuplicatedCode")

package net.rsprot.protocol.game.outgoing.info.npcinfo

import com.github.michaelbull.logging.InlineLogger
import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufAllocator
import net.rsprot.buffer.bitbuffer.BitBuf
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.game.outgoing.info.ByteBufRecycler
import net.rsprot.protocol.game.outgoing.info.StablePackets
import net.rsprot.protocol.game.outgoing.info.exceptions.InfoProcessException
import net.rsprot.protocol.game.outgoing.info.util.PacketResult
import net.rsprot.protocol.game.outgoing.info.util.ReferencePooledObject
import net.rsprot.protocol.game.outgoing.info.util.UnsortedTopKArray
import net.rsprot.protocol.game.outgoing.info.worldentityinfo.WorldEntityInfo
import net.rsprot.protocol.internal.RSProtFlags
import net.rsprot.protocol.internal.checkCommunicationThread
import net.rsprot.protocol.internal.client.ClientTypeMap
import net.rsprot.protocol.internal.game.outgoing.info.CoordGrid
import net.rsprot.protocol.internal.game.outgoing.info.npcinfo.encoder.NpcResolutionChangeEncoder
import net.rsprot.protocol.internal.game.outgoing.info.util.ZoneIndexStorage
import net.rsprot.protocol.message.ConsumableMessage
import net.rsprot.protocol.update.NpcMembership
import net.rsprot.protocol.update.UpdateBatch
import java.nio.ByteBuffer
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract
import kotlin.math.max

/**
 * An implementation of the npc info packet.
 * This class is responsible for bringing together all the bits of the npc info protocol,
 * including copying all the pre-built buffers that were made beforehand.
 * @property allocator the byte buffer allocator used to allocate new buffers to be used
 * for the npc info packet, as well as the pre-built extended info buffers.
 * @property repository the npc avatar repository, keeping track of every npc avatar that exists
 * in the game.
 * @property oldSchoolClientType the client the player owning this npc info packet is on
 * @property localPlayerIndex the index of the local player that owns this npc info packet.
 * @property zoneIndexStorage the zone index storage is used to look up the indices of NPCs near
 * the player in an efficient manner.
 * @property lowResolutionToHighResolutionEncoders a client map of low resolution to high resolution
 * change encoders, used to move a npc into high resolution for the given player.
 * As this is scrambled, a separate client-specific implementation is required.
 * @property filter a npc avatar filter that must be passed to add/keep a npc in high resolution.
 */
@OptIn(ExperimentalUnsignedTypes::class)
@Suppress("ReplaceUntilWithRangeUntil")
public class NpcInfo internal constructor(
    private val allocator: ByteBufAllocator,
    private val repository: NpcAvatarRepository,
    private var oldSchoolClientType: OldSchoolClientType,
    internal var localPlayerIndex: Int,
    private val zoneIndexStorage: ZoneIndexStorage,
    private val lowResolutionToHighResolutionEncoders: ClientTypeMap<NpcResolutionChangeEncoder>,
    private val detailsStorage: NpcInfoWorldDetailsStorage,
    private val recycler: ByteBufRecycler,
    private val filter: NpcAvatarFilter?,
    private var worldEntityInfo: WorldEntityInfo?,
) : ReferencePooledObject<WorldEntityInfo> {
    private var reconnected = false

    internal fun residentView(coord: CoordGrid): Int {
        val root = details[ROOT_WORLD] ?: return -1
        val world = worldEntityInfo ?: return -1
        if (oldSchoolClientType != OldSchoolClientType.DESKTOP || activeWorlds.size != 1 ||
            !lowResolutionToHighResolutionEncoders[oldSchoolClientType].residentDesktop ||
            root.normalPrioritySoftCap + root.lowPriorityCap != MAX_HIGH_RESOLUTION_NPCS ||
            root.observerExtendedInfoFlags.dirty || renderDistance !in 0..31 || zoneSearchRadius != 3 ||
            coord != localPlayerCurrentCoord || root.largeUpdate || reconnected
        ) {
            return -1
        }
        return (renderDistance shl 1) or if (world.isVisible(localPlayerLastCoord, coord, 31)) 0 else 1
    }

    internal fun seedResident(seed: java.nio.IntBuffer) {
        val root = checkNotNull(details[ROOT_WORLD])
        val base = 2048 * 2048 + (localPlayerIndex - 1) * 150
        seed.put(base, root.highResolutionNpcIndexCount)
        for (i in 0 until root.highResolutionNpcIndexCount) {
            seed.put(base + 1 + i, root.highResolutionNpcIndices[i].toInt())
        }
    }

    internal fun publishResident(
        output: UpdateBatch.MappedPackets,
        observers: NpcObserverChanges,
    ) {
        publishMapped(output.residentPacket(localPlayerIndex))
        val root = checkNotNull(details[ROOT_WORLD])
        val count = output.count(localPlayerIndex)
        val indices = root.highResolutionNpcIndices
        if (!output.npcListChanged(localPlayerIndex)) {
            if (root.lowPriorityCount > 0) updatePriorities(root, count)
            return
        }
        // The GPU already knows the old and new slots. A teleport which
        // re-adds the same NPC must not change the observer count.
        for (word in 0..2) {
            var removed = output.npcChanges(localPlayerIndex, word, false)
            while (removed != 0L) {
                val slot = word * 64 + removed.countTrailingZeroBits()
                val id = indices[slot].toInt()
                observers.record(id, localPlayerIndex, false)
                removed = removed and (removed - 1)
            }
            var added = output.npcChanges(localPlayerIndex, word, true)
            while (added != 0L) {
                val slot = word * 64 + added.countTrailingZeroBits()
                val id = output.member(localPlayerIndex, slot)
                observers.record(id, localPlayerIndex, true)
                added = added and (added - 1)
            }
        }
        output.copyMembers(localPlayerIndex, indices.asShortArray(), count)
        root.highResolutionNpcIndexCount = count
        updatePriorities(root, count)
    }

    private fun updatePriorities(
        root: NpcInfoWorldDetails,
        count: Int,
    ) {
        root.clearPriorities()
        root.normalPriorityCount = minOf(count, root.normalPrioritySoftCap)
        for (i in root.normalPriorityCount until count) root.incrementPriority(i, false)
    }

    internal fun matchesCell(
        owners: IntArray,
        key: Int,
        count: Int,
        coord: CoordGrid,
    ): Boolean {
        val root = details[ROOT_WORLD] ?: return false
        if (oldSchoolClientType != OldSchoolClientType.DESKTOP || activeWorlds.size != 1 ||
            root.highResolutionNpcIndexCount != count || count > root.normalPrioritySoftCap + root.lowPriorityCap ||
            root.observerExtendedInfoFlags.dirty || renderDistance !in 0..31 || zoneSearchRadius != 3 ||
            coord != localPlayerCurrentCoord || worldEntityInfo?.isVisible(localPlayerLastCoord, coord, 31) != true
        ) {
            return false
        }
        for (i in 0 until count) {
            if (owners[root.highResolutionNpcIndices[i].toInt()] != key) return false
        }
        return true
    }

    internal fun writeList(scene: StablePackets) {
        val root = checkNotNull(details[ROOT_WORLD])
        scene.list(
            root.highResolutionNpcIndices.asShortArray(),
            root.highResolutionNpcIndexCount,
            localPlayerIndex,
            true,
        )
    }

    internal fun publishMapped(packet: ByteBuf) {
        val root = checkNotNull(details[ROOT_WORLD])
        root.lastCycleHighResolutionNpcIndexCount = root.highResolutionNpcIndexCount
        root.buffer = packet
    }

    internal fun publishStable(packet: ByteBuffer) {
        allocBuffer(ROOT_WORLD, packet.remaining()).writeBytes(packet)
    }

    /**
     * The maximum render distance how far a player will see other NPCs.
     * Unlike with player info, this does not automatically resize to accommodate for nearby NPCs,
     * as it is almost impossible for such a scenario to happen in the first place.
     * It is confirmed that OldSchool RuneScape does not do it either.
     */
    private var renderDistance: Int = DEFAULT_DISTANCE

    /**
     * The radius in zones (8x8 tile blocks) to iterate over, in order to find NPCs to add
     * to high resolution. After this iteration, the npc must still pass the distance checks,
     * as well as build area checks.
     */
    private var zoneSearchRadius: Int = DEFAULT_ZONE_SEARCH_RADIUS

    /**
     * The exception that was caught during the processing of this player's npc info packet.
     * This exception will be propagated further during the [toPacketResult] function call,
     * allowing the server to handle it properly at a per-player basis.
     */
    @Volatile
    internal var exception: Exception? = null

    /**
     * An array of world details, containing all the player info properties specific to a single world.
     * Index zero is the root world.
     */
    internal val details: Array<NpcInfoWorldDetails?> = arrayOfNulls(WORLD_ENTITY_CAPACITY)

    // Keep the original ascending traversal order without scanning 2048 empty slots per phase.
    internal val activeWorlds: ArrayList<NpcInfoWorldDetails> = ArrayList(1)

    /**
     * The last cycle's coordinate of the local player, used to perform faster npc removal.
     * If the player moves a greater distance than the [NpcInfo.renderDistance], we can make the assumption
     * that all the existing high-resolution NPCs need to be removed, and thus remove them
     * in a simplified manner, rather than applying a coordinate check on each one. This commonly
     * occurs whenever a player teleports far away.
     */
    internal var localPlayerLastCoord: CoordGrid = CoordGrid.INVALID

    /**
     * The current coordinate of the local player used for the calculations of this npc info
     * packet. This will be cross-referenced against NPCs to ensure they are within distance.
     */
    internal var localPlayerCurrentCoord: CoordGrid = CoordGrid.INVALID

    /**
     * An array of NPCs which are marked as specific-visible. Any NPC avatar that was explicitly marked
     * as visible-to-specific-only will only render to players that mark that avatar's index as specific
     * visible. Anyone else will be unable to see such NPCs.
     */
    internal val specificVisible: LongArray = LongArray((NPC_INFO_CAPACITY + 1) ushr 6)
    private val normalPriorityTopKArray = UnsortedTopKArray(MAX_HIGH_RESOLUTION_NPCS)
    private val lowPriorityTopKArray = UnsortedTopKArray(MAX_HIGH_RESOLUTION_NPCS)

    override fun isDestroyed(): Boolean = this.exception != null

    /**
     * Allocates a new NPC info tracking object for the respective [worldId],
     * keeping track of everyone that's within this new world entity.
     * @param worldId the new world entity id
     */
    public fun allocateWorld(worldId: Int) {
        checkCommunicationThread()
        if (isDestroyed()) return
        require(worldId in 0..<WORLD_ENTITY_CAPACITY) {
            "World id out of bounds: $worldId"
        }
        val existing = details[worldId]
        require(existing == null) {
            "World $worldId already allocated."
        }
        val world = detailsStorage.poll(worldId)
        details[worldId] = world
        activeWorlds.add(activeWorlds.binarySearchBy(worldId) { it.worldId }.inv(), world)
    }

    /**
     * Destroys NPC info tracking for the specified [worldId].
     * This is intended to be used when one of the world entities leaves the render distance.
     */
    public fun destroyWorld(worldId: Int) {
        checkCommunicationThread()
        if (isDestroyed()) return
        require(worldId in 0..<WORLD_ENTITY_CAPACITY) {
            "World id out of bounds: $worldId"
        }
        val existing = details[worldId]
        require(existing != null) {
            "World $worldId does not exist."
        }
        releaseObservers(existing)
        detailsStorage.push(existing)
        activeWorlds.remove(existing)
        details[worldId] = null
    }

    /**
     * Gets the world details implementation of the specified [worldId].
     */
    private fun getDetails(worldId: Int): NpcInfoWorldDetails {
        require(worldId in 0..<WORLD_ENTITY_CAPACITY) {
            "World id out of bounds: $worldId"
        }

        val details = details[worldId]
        return checkNotNull(details) {
            "World info details not allocated for world $worldId"
        }
    }

    /**
     * Gets the world details implementation of the specified [worldId], or null if it doesn't exist.
     * This function will throw an exception if it is called post-deallocation for the root world,
     * as it will then be deallocated.
     */
    private fun getDetailsOrNull(worldId: Int): NpcInfoWorldDetails? {
        if (worldId !in 0..<WORLD_ENTITY_CAPACITY) {
            return null
        }
        val details = details[worldId]
        return details
    }

    /**
     * Gets the high resolution indices of the given [worldId] in a new arraylist of integers.
     * The list is initialized to an initial capacity equal to the high resolution npc index count.
     * @param worldId the worldId to collect the indices from. For root world, use [ROOT_WORLD].
     * @throws IllegalArgumentException if the world id is not in range of 0..<2048.
     * @throws IllegalStateException if the provided world has not been allocated. It is up to the
     * caller to ensure the world they're accessible is available. Root world will always be available
     * as long as the given info object is allocated.
     * @return the newly created arraylist of indices
     */
    public fun getHighResolutionIndices(worldId: Int): ArrayList<Int> {
        checkCommunicationThread()
        if (isDestroyed()) return ArrayList(0)
        val details = getDetails(worldId)
        val collection = ArrayList<Int>(details.highResolutionNpcIndexCount)
        for (i in 0..<details.highResolutionNpcIndexCount) {
            val index = details.highResolutionNpcIndices[i].toInt()
            collection.add(index)
        }
        return collection
    }

    /**
     * Gets the high resolution indices of the given [worldId] in a new arraylist of integers, or null
     * if the provided world does not exist.
     * The list is initialized to an initial capacity equal to the high resolution npc index count.
     * @param worldId the worldId to collect the indices from. For root world, use [ROOT_WORLD].
     * @throws IllegalArgumentException if the world id is not in range of 0..<2048.
     * @throws IllegalStateException if the provided world has not been allocated. It is up to the
     * caller to ensure the world they're accessible is available. Root world will always be available
     * as long as the given info object is allocated.
     * @return the newly created arraylist of indices, or null if the world does not exist.
     */
    public fun getHighResolutionIndicesOrNull(worldId: Int): ArrayList<Int>? {
        checkCommunicationThread()
        if (isDestroyed()) return null
        val details = getDetailsOrNull(worldId) ?: return null
        val collection = ArrayList<Int>(details.highResolutionNpcIndexCount)
        for (i in 0..<details.highResolutionNpcIndexCount) {
            val index = details.highResolutionNpcIndices[i].toInt()
            collection.add(index)
        }
        return collection
    }

    /**
     * Appends the high resolution indices of the given [worldId] to the provided
     * [collection]. This can be used to determine which NPCs the player is currently
     * seeing in the client. Servers often rely on this metric to determine things
     * such as aggression/hunt.
     * @param worldId the worldId to collect the indices from. For root world, use [ROOT_WORLD].
     * @param collection the mutable collection of integer indices to append the indices into.
     * @param throwExceptionIfNoWorld whether to throw an exception if the world does not exist.
     * @throws IllegalArgumentException if the world id is not in range of 0..<2048,
     * as long as [throwExceptionIfNoWorld] is true.
     * @throws IllegalStateException if the provided world has not been allocated. It is up to the
     * caller to ensure the world they're accessible is available. Root world will always be available
     * as long as the given info object is allocated. This will only be thrown if [throwExceptionIfNoWorld]
     * is true.
     * @return the provided [collection] to chaining.
     */
    @JvmOverloads
    public fun <T> appendHighResolutionIndices(
        worldId: Int,
        collection: T,
        throwExceptionIfNoWorld: Boolean = true,
    ): T where T : MutableCollection<Int> {
        checkCommunicationThread()
        if (isDestroyed()) return collection
        val details =
            if (throwExceptionIfNoWorld) {
                getDetails(worldId)
            } else {
                getDetailsOrNull(worldId) ?: return collection
            }
        for (i in 0..<details.highResolutionNpcIndexCount) {
            val index = details.highResolutionNpcIndices[i].toInt()
            collection.add(index)
        }
        return collection
    }

    /**
     * Returns the backing byte buffer holding all the computed information.
     * @throws IllegalStateException if the buffer is null, meaning it has no yet been
     * initialized for this cycle.
     */
    @Throws(IllegalStateException::class)
    private fun backingBuffer(worldId: Int): ByteBuf = checkNotNull(getDetails(worldId).buffer)

    /**
     * Returns the backing byte buffer holding all the computed information.
     * @throws IllegalStateException if the buffer is null, meaning it has no yet been
     * initialized for this cycle.
     */
    @Throws(IllegalStateException::class)
    private fun backingBuffer(details: NpcInfoWorldDetails): ByteBuf = checkNotNull(details.buffer)

    /**
     * Sets the render distance, meaning how far the player can see NPCs.
     * Note that you may need to also call [setZoneSearchRadius] to increase
     * the search range for new NPCs.
     * @param num the distance from which NPCs become visible
     */
    public fun setRenderDistance(num: Int) {
        checkCommunicationThread()
        if (isDestroyed()) return
        this.renderDistance = num
    }

    /**
     * Resets the render distance back to a default value of 15 tile radius.
     */
    public fun resetRenderDistance() {
        checkCommunicationThread()
        if (isDestroyed()) return
        this.renderDistance = DEFAULT_DISTANCE
    }

    /**
     * Sets the search radius in zones (8x8 tile blocks) to look for NPCs around the player's
     * current coordinate.
     * @param radius the radius in zones to search for. The default is 3.
     * Note that setting the radius negative disables searching for NPCs altogether,
     * and ends up removing any existing ones.
     */
    public fun setZoneSearchRadius(radius: Int) {
        checkCommunicationThread()
        if (isDestroyed()) return
        this.zoneSearchRadius = radius
    }

    /**
     * Sets the priority threshold caps for how many NPCs can render at once in
     * either of the priority groups.
     *
     * @param worldId the world id to set the caps for.
     * @param lowPriorityCap the maximum number of NPCs that can render at once with the low priority.
     * If the low priority cap has been reached, no more NPCs with the low priority will be able to be
     * added to high resolution.
     * @param normalPrioritySoftCap the maximum number of normal priority NPCs that can render at once.
     * Note that if the normal priority cap is reached, the low priority group will be utilized instead.
     * In such cases, it is possible to end up with more normal priority NPCs than what is indicated by
     * the soft cap.
     */
    public fun setPriorityCaps(
        worldId: Int,
        lowPriorityCap: Int,
        normalPrioritySoftCap: Int,
    ) {
        if (isDestroyed()) return
        require(lowPriorityCap >= 0) {
            "Low priority cap cannot be negative."
        }
        require(normalPrioritySoftCap >= 0) {
            "Normal priority soft cap cannot be negative."
        }
        require(lowPriorityCap + normalPrioritySoftCap <= MAX_HIGH_RESOLUTION_NPCS) {
            "The sum of low priority cap and normal priority soft cap must be $MAX_HIGH_RESOLUTION_NPCS or fewer."
        }
        val world = getDetails(worldId)
        world.lowPriorityCap = lowPriorityCap
        world.normalPrioritySoftCap = normalPrioritySoftCap
    }

    /**
     * Marks the specified NPC's [avatar] as specific-visible, meaning the NPC will render
     * to this player if other conditions are met. Anyone that hasn't marked it as specific
     * will be unable to see that NPC.
     * @param avatar the NPC avatar whom to mark as specific-visible.
     * @throws IllegalArgumentException if the [avatar] was not allocated as specific-only.
     */
    public fun setSpecific(avatar: NpcAvatar) {
        if (isDestroyed()) return
        require(avatar.details.specific) {
            "Only avatars that are marked as specific-only can be marked as specific."
        }
        setSpecific(avatar.details.index)
    }

    /**
     * Clears the specified NPC's [avatar] as specific-visible.
     * @param avatar the NPC avatar whom to unmark as specific-visible.
     * @throws IllegalArgumentException if the [avatar] was not allocated as specific-only.
     */
    public fun clearSpecific(avatar: NpcAvatar) {
        if (isDestroyed()) return
        require(avatar.details.specific) {
            "Only avatars that are marked as specific-only can be unmarked as specific."
        }
        unsetSpecific(avatar.details.index)
    }

    /**
     * Checks whether the [avatar] is specific-visible.
     * @param avatar the avatar of the NPC whom to check.
     * @return whether the NPC has been marked as specific-visible.
     */
    public fun isSpecific(avatar: NpcAvatar): Boolean {
        if (isDestroyed()) return false
        return isSpecific(avatar.details.index)
    }

    /**
     * Gets a new instance of an ArrayList containing the indices of all the NPCs that are
     * still marked as specific to us. Note that any NPC which was originally marked as
     * specific, but got deallocated at some point will not be part of this collection,
     * as deallocated NPCs automatically unset as specific on all relevant players.
     *
     * This function is best used before a player logs out, to clear any associated specific
     * NPCs. The returned collection is a new mutable ArrayList - servers are free to
     * utilize or mutate this however they want, should they wish to do so. Note that
     * this function needs to be called before deallocating NPC info.
     *
     * @return an ArrayList of NPC indices that are marked as specific and have not yet
     * been deallocated from the game. These NPCs may still be in the inaccessible AKA dead state.
     */
    public fun getSpecificIndices(): ArrayList<Int> {
        if (isDestroyed()) return ArrayList(0)
        val list = ArrayList<Int>(0)
        val array = this.specificVisible
        for (i in array.indices) {
            val vis = array[i]
            // Quickly skip over 64 NPCs if there are no specifics
            if (vis == 0L) continue
            // Otherwise, do a regular length-64 iteration
            // While this could be improved with more complicated nextSetBit() computations,
            // given the nature of this function and how rarely specific NPCs are actually used,
            // it is not worth the hassle.
            val start = i * Long.SIZE_BITS
            val end = start + Long.SIZE_BITS
            for (index in start..<end) {
                if (isSpecific(index)) {
                    list.add(index)
                }
            }
        }
        return list
    }

    /**
     * Checks whether the NPC at the specified [index] is specific-visible.
     * @param index the absolute index of the NPC to check.
     * @return whether the NPC has been marked as specific-visible.
     */
    private fun isSpecific(index: Int): Boolean {
        val longIndex = index ushr 6
        val bit = 1L shl (index and 0x3F)
        return this.specificVisible[longIndex] and bit != 0L
    }

    /**
     * Sets the NPC at index [index] as specific-visible.
     * @param index the absolute index of the NPC to set as specific.
     */
    private fun setSpecific(index: Int) {
        val longIndex = index ushr 6
        val bit = 1L shl (index and 0x3F)
        val cur = this.specificVisible[longIndex]
        if (cur and bit == 0L) repository.changes?.dirty?.set(index)
        this.specificVisible[longIndex] = cur or bit
    }

    /**
     * Clears the specific [index] flag from the specific visible NPCs bit array.
     * @param index the absolute index of the NPC to clear.
     */
    internal fun unsetSpecific(index: Int) {
        val longIndex = index ushr 6
        val bit = 1L shl (index and 0x3F)
        val cur = this.specificVisible[longIndex]
        if (cur and bit != 0L) repository.changes?.dirty?.set(index)
        this.specificVisible[longIndex] = cur and bit.inv()
    }

    /**
     * Synchronizes the worlds based on world entity info, by removing/allocating
     * world info details depending on which worlds are available.
     */
    internal fun synchronizeWorlds() {
        val info =
            worldEntityInfo
                ?: error("World entity info not available")
        for (index in info.getRemovedWorldEntityIndices()) {
            this.destroyWorld(index)
        }
        for (index in info.getAddedWorldEntityIndices()) {
            this.allocateWorld(index)
        }
    }

    @Suppress("NOTHING_TO_INLINE")
    @JvmSynthetic
    public inline fun internalPacketResult(worldId: Int): PacketResult<NpcInfoPacket> {
        return toPacketResult(worldId)
    }

    /**
     * Turns the previously-computed npc info into a packet instance
     * which can be flushed to the client, or an exception if one was thrown while
     * building the packet.
     * @return the npc packet instance in a [PacketResult].
     */
    @PublishedApi
    internal fun toPacketResult(worldId: Int): PacketResult<NpcInfoPacket> {
        val exception = this.exception
        if (exception != null) {
            return PacketResult.failure(
                InfoProcessException(
                    "Exception occurred during npc info processing for index $localPlayerIndex",
                    exception,
                ),
            )
        }
        val details =
            getDetailsOrNull(worldId)
                ?: return PacketResult.failure(
                    IllegalStateException("World $worldId does not exist."),
                )
        val previousPacket =
            details.previousPacket
                ?: return PacketResult.failure(
                    IllegalStateException("Previous npc info packet not calculated."),
                )

        return PacketResult.success(previousPacket)
    }

    /**
     * Allocates a new buffer, using the exact initial size when the packet is already assembled.
     * The old [NpcInfoWorldDetails.buffer] will not be released, as that is the duty of the encoder class.
     */
    @Suppress("DuplicatedCode")
    private fun allocBuffer(
        worldId: Int,
        size: Int = BUF_CAPACITY,
    ): ByteBuf {
        val details = getDetails(worldId)
        // Acquire a new buffer with each cycle, in case the previous one isn't fully written out yet
        val buffer = allocator.buffer(size, BUF_CAPACITY)
        details.buffer = buffer
        details.lastCycleHighResolutionNpcIndexCount = details.highResolutionNpcIndexCount
        recycler += buffer
        return buffer
    }

    /**
     * Updates the root world coordinate of the local player.
     * @param coordGrid the coordgrid of the player
     */
    internal fun updateRootCoord(coordGrid: CoordGrid) {
        checkCommunicationThread()
        if (isDestroyed()) return
        this.localPlayerCurrentCoord = coordGrid
    }

    /**
     * Computes the high resolution and low resolution bitcodes for this given player,
     * additionally marks down which NPCs need to furthermore send their extended info
     * updates.
     */
    internal fun compute(
        details: NpcInfoWorldDetails,
        batch: UpdateBatch,
    ) {
        val renderDistance = this.renderDistance
        val zoneSearchRadius = this.zoneSearchRadius
        val buffer = allocBuffer(details.worldId)
        val membership = NpcMembership.current()
        membership.begin()
        for (i in 0..<details.highResolutionNpcIndexCount) {
            membership.retain(details.highResolutionNpcIndices[i].toInt())
        }
        search(details, renderDistance, zoneSearchRadius)
        membership.select(normalPriorityTopKArray.indices, normalPriorityTopKArray.size, true)
        membership.select(lowPriorityTopKArray.indices, lowPriorityTopKArray.size, false)
        batch.writer(buffer).use { bitBuffer ->
            val fragmented = processHighResolution(details, bitBuffer, renderDistance, zoneSearchRadius)
            if (fragmented) {
                details.defragmentIndices()
            }
            membership.begin()
            rebuildPriorities(details, membership)
            details.pendingObserverIndex = details.highResolutionNpcIndexCount
            if (details.worldId == ROOT_WORLD) {
                processRootWorldLowResolution(details, bitBuffer, zoneSearchRadius)
            } else {
                processLowResolution(details, bitBuffer)
            }
            // Terminate the low-resolution processing block if there are extended info
            // blocks after that; if not, the loop ends naturally due to not enough
            // readable bits remaining (at most would have 7 bits remaining due to
            // the bit writer closing, which "finishes" the current byte).
            if (details.extendedInfoCount > 0) {
                bitBuffer.pBits(16, 0xFFFF)
            }
        }
    }

    /**
     * Registers additions only after every world has removed its old observations for this player.
     */
    internal fun registerNewObservers(details: NpcInfoWorldDetails) {
        var cur = details.pendingObserverIndex
        val count = details.highResolutionNpcIndexCount
        val arr = details.highResolutionNpcIndices
        val local = localPlayerIndex
        try {
            while (cur < count) {
                val npcIndex = arr[cur].toInt()
                repository.getOrNull(npcIndex)?.addObserver(local)
                cur++
            }
        } finally {
            details.pendingObserverIndex = if (cur >= count) Int.MAX_VALUE else cur
        }
    }

    /**
     * Synchronizes the last coordinate of the local player with the current coordinate
     * set previously in this cycle. This is simply to help make removal of all NPCs
     * in high resolution more efficient, as we can avoid distance checks against every
     * NPC, and only do so against the player's last coordinate.
     */
    internal fun afterUpdate() {
        reconnected = false
        this.localPlayerLastCoord = this.localPlayerCurrentCoord
        for (details in activeWorlds) {
            details.extendedInfoCount = 0
            details.observerExtendedInfoFlags.reset()

            val previousPacket = details.previousPacket
            if (previousPacket is ConsumableMessage) {
                if (!previousPacket.isConsumed()) {
                    logger.warn {
                        "Previous npc info packet was calculated but " +
                            "not sent out to the client for world ${details.worldId} for player $localPlayerIndex!"
                    }
                }
            }
            val buffer = backingBuffer(details.worldId)
            val isEmpty = isEmptyPacket(details, buffer)
            details.previousPacket =
                if (details.largeUpdate) {
                    NpcInfoLargeV6(buffer, isEmpty)
                } else {
                    NpcInfoSmallV6(buffer, isEmpty)
                }

            details.largeUpdate = false
        }
    }

    /**
     * Checks if the NPC info packet can be considered as fully empty.
     * This means there were no high resolution NPCs in the last cycle,
     * nor are there any in this cycle.
     * @param details
     */
    private fun isEmptyPacket(
        details: NpcInfoWorldDetails,
        buffer: ByteBuf,
    ): Boolean {
        // If there were any high resolution NPCs in the last cycle, it cannot be considered empty,
        // as it is possible for us to just send the new count as 0 that tells the client to
        // clear all high resolution NPCs.
        if (details.lastCycleHighResolutionNpcIndexCount != 0) {
            return false
        }
        val readableBytes = buffer.readableBytes()
        if (readableBytes == 0) {
            return true
        }
        if (readableBytes > 1) {
            return false
        }
        // Only return true if the new high resolution NPC count is also zero.
        return buffer.getByte(buffer.readerIndex()).toInt() == 0
    }

    /**
     * Writes the extended info blocks over to the backing buffer, based on the indices
     * of the NPCs from whom we requested extended info updates prior in this cycle.
     */
    internal fun putExtendedInfo(details: NpcInfoWorldDetails) {
        val jagBuffer = backingBuffer(details).toJagByteBuf()
        for (i in 0 until details.extendedInfoCount) {
            val index = details.extendedInfoIndices[i].toInt()
            val other = repository.getOrNull(index)
            if (other == null) {
                // If other is null at this point, it means it was destroyed mid-processing at an earlier
                // stage. In order to avoid the issue escalating further by throwing errors for every player
                // that was in vicinity of the NPC that got destroyed, we simply write no-mask-update,
                // even though a mask update was requested at an earlier stage.
                // The next game tick, the NPC will be removed as the info is null, which is one of
                // the conditions for removing a NPC from tracking.
                jagBuffer.p1(0)
                continue
            }
            val observerFlag = details.observerExtendedInfoFlags.getFlag(i)
            other.extendedInfo.pExtendedInfo(
                oldSchoolClientType,
                jagBuffer,
                localPlayerIndex,
                i,
                details.extendedInfoCount - i,
                observerFlag,
            )
        }
    }

    /**
     * Processes high resolution, existing, NPCs by writing their movements/extended info updates,
     * or removes them altogether if need be.
     * @param buffer the buffer into which to write the bitcode information.
     * @param renderDistance the maximum render distance how far a NPC can be seen.
     * If the npc is farther away from the local player than the provided render distance,
     * they will be removed from high resolution view.
     * @param zoneSearchRadius the number of zones to search for.
     * @return whether any high resolution npcs were removed in the middle of the
     * array. This does not include the npcs dropped off at the end.
     * This is necessary to determine whether we need to defragment the array (ie remove any
     * gaps that were produced by removing npcs in the middle of the array).
     */
    private fun processHighResolution(
        details: NpcInfoWorldDetails,
        buffer: BitBuf,
        renderDistance: Int,
        zoneSearchRadius: Int,
    ): Boolean {
        // If no one to process, skip
        if (details.highResolutionNpcIndexCount == 0) {
            buffer.pBits(8, 0)
            return false
        }
        val worldEntityInfo =
            checkNotNull(this.worldEntityInfo) {
                "World entity info is null"
            }
        // If our coordinate compared to last cycle changed more than 'radius'
        // tiles, every NPC in our local view would be removed anyhow,
        // so by sending the count as 0, client automatically removes everyone
        if (zoneSearchRadius < 0 ||
            !worldEntityInfo.isVisible(
                localPlayerLastCoord,
                localPlayerCurrentCoord,
                max((zoneSearchRadius shl 3) + 7, renderDistance),
            )
        ) {
            buffer.pBits(8, 0)
            // While it would be more efficient to just... not do this block below,
            // the reality is there are ~25k static npcs in the game alone,
            // and by tracking the observer counts we can omit computing
            // extended info as well as high resolution movement blocks
            // for any npc that doesn't have a player near them,
            // which, even at full world, will be the majority of npcs.
            for (i in 0..<details.highResolutionNpcIndexCount) {
                val npcIndex = details.highResolutionNpcIndices[i].toInt()
                val avatar = repository.getOrNull(npcIndex) ?: continue
                avatar.removeObserver(localPlayerIndex)
            }
            details.highResolutionNpcIndexCount = 0
            details.clearPriorities()
            return false
        }
        // Iterate NPCs in a backwards order until the first npc who should not be removed
        // everyone else will be automatically dropped off by the client if the count
        // transmitted is less than what the client currently knows about
        for (i in details.highResolutionNpcIndexCount - 1 downTo 0) {
            val npcIndex = details.highResolutionNpcIndices[i].toInt()
            val avatar = repository.getOrNull(npcIndex)
            if (!removeHighResolutionNpc(
                    worldEntityInfo,
                    details.worldId,
                    avatar,
                    renderDistance,
                )
            ) {
                break
            }
            details.highResolutionNpcIndexCount--
            avatar?.removeObserver(localPlayerIndex)
            details.decrementPriority(i)
        }
        val processedCount = details.highResolutionNpcIndexCount
        buffer.pBits(8, processedCount)
        var chunk = 0
        var used = 0
        for (i in 0..<processedCount) {
            // A run is the widest movement at 11 bits. Never cross a 32-bit field.
            if (used > 21) {
                buffer.pBits(used, chunk)
                used = 0
                chunk = 0
            }
            val npcIndex = details.highResolutionNpcIndices[i].toInt()
            val avatar = repository.getOrNull(npcIndex)
            if (removeHighResolutionNpc(
                    worldEntityInfo,
                    details.worldId,
                    avatar,
                    renderDistance,
                )
            ) {
                chunk = (chunk shl 3) or 7
                used += 3
                details.highResolutionNpcIndices[i] = NPC_INDEX_TERMINATOR
                details.highResolutionNpcIndexCount--
                avatar?.removeObserver(localPlayerIndex)
                details.decrementPriority(i)
                continue
            }
            if (avatar.extendedInfo.flags != 0) {
                details.extendedInfoIndices[details.extendedInfoCount++] = npcIndex.toUShort()
            }
            val movementBuffer =
                checkNotNull(avatar.highResMovementBuffer) {
                    "High resolution movement buffer is null for $avatar"
                }
            val width = movementBuffer.readableBits()
            val bits = movementBuffer.gBitsLong(movementBuffer.readerIndex(), width).toInt()
            chunk = (chunk shl width) or bits
            used += width
        }
        if (used != 0) buffer.pBits(used, chunk)
        return processedCount != details.highResolutionNpcIndexCount
    }

    /**
     * Checks whether to remove a high resolution npc from the high resolution view.
     * @param avatar the avatar of the high resolution npc, or null.
     * @param renderDistance the maximum render distance how far the npc can be without
     * being removed.
     * @return whether to remove the npc from the high resolution view.
     */
    @OptIn(ExperimentalContracts::class)
    private fun removeHighResolutionNpc(
        worldEntityInfo: WorldEntityInfo,
        worldId: Int,
        avatar: NpcAvatar?,
        renderDistance: Int,
    ): Boolean {
        contract {
            returns(false) implies (avatar != null)
        }
        if (avatar == null ||
            !isSelected(avatar) ||
            avatar.details.inaccessible ||
            avatar.details.isTeleporting() ||
            avatar.details.allocateCycle == NpcInfoProtocol.cycleCount
        ) {
            return true
        }
        if (avatar.details.specific) {
            if (!isSpecific(avatar.details.index)) {
                return true
            }
        }
        // Root NPCs already passed the footprint and build area checks in searchZones via isSelected.
        if (worldId != ROOT_WORLD &&
            !worldEntityInfo.isVisible(
                this.localPlayerCurrentCoord,
                avatar.details.currentCoord,
                max(renderDistance, avatar.details.renderDistance),
            )
        ) {
            return true
        }
        val filter = this.filter
        return filter != null &&
            !filter.accept(localPlayerIndex, avatar.details.index)
    }

    private fun search(
        details: NpcInfoWorldDetails,
        renderDistance: Int,
        zoneSearchRadius: Int,
    ) {
        val maxSize = details.normalPrioritySoftCap + details.lowPriorityCap
        normalPriorityTopKArray.reset(maxSize)
        lowPriorityTopKArray.reset(details.lowPriorityCap)
        if (details.worldId == ROOT_WORLD) {
            searchRootWorld(renderDistance, zoneSearchRadius)
        } else {
            searchWorld(details)
        }
        val normalSpill = (normalPriorityTopKArray.size - details.normalPrioritySoftCap).coerceAtLeast(0)
        lowPriorityTopKArray.trimToSize((details.lowPriorityCap - normalSpill).coerceAtLeast(0))
    }

    private fun searchWorld(details: NpcInfoWorldDetails) {
        val worldEntityInfo = checkNotNull(this.worldEntityInfo) { "World entity info is null" }
        val world = worldEntityInfo.getAvatar(details.worldId) ?: return
        val coord = localPlayerCurrentCoord
        val currentWorld = worldEntityInfo.getWorldEntity(coord) == details.worldId
        val level =
            if (currentWorld) {
                coord.level
            } else {
                world.activeLevel
            }
        val startX = world.southWestZoneX
        val startZ = world.southWestZoneZ
        val endX = startX + world.sizeX
        val endZ = startZ + world.sizeZ
        val center =
            if (currentWorld) {
                coord
            } else {
                // Use the centre of the worldentity as they're on different world spaces
                CoordGrid(level, (startX + endX) shl 2, (startZ + endZ) shl 2)
            }
        // World entity offsets are relative to its south-west corner.
        val maxZones = (LARGE_MAX_OFFSET + 1) shr 3
        val limitX = minOf(endX, startX + maxZones)
        val limitZ = minOf(endZ, startZ + maxZones)
        searchZones(level, startX, startZ, limitX, limitZ, center, false, 0)
    }

    private fun searchRootWorld(
        renderDistance: Int,
        zoneSearchRadius: Int,
    ) {
        if (zoneSearchRadius < 0) {
            return
        }
        val worldEntityInfo = checkNotNull(this.worldEntityInfo) { "World entity info is null" }
        val center = worldEntityInfo.getCoordGridInRootWorld(localPlayerCurrentCoord)
        val startX = ((center.x shr 3) - zoneSearchRadius).coerceAtLeast(0)
        val startZ = ((center.z shr 3) - zoneSearchRadius).coerceAtLeast(0)
        val endX = ((center.x shr 3) + zoneSearchRadius).coerceAtMost(0x7FF) + 1
        val endZ = ((center.z shr 3) + zoneSearchRadius).coerceAtMost(0x7FF) + 1
        searchZones(center.level, startX, startZ, endX, endZ, center, true, renderDistance)
    }

    private fun searchZones(
        level: Int,
        startX: Int,
        startZ: Int,
        endX: Int,
        endZ: Int,
        center: CoordGrid,
        checkDistance: Boolean,
        renderDistance: Int,
    ) {
        val worldEntityInfo =
            checkNotNull(this.worldEntityInfo) {
                "World entity info is null"
            }
        val filter = this.filter
        val membership = NpcMembership.current()
        val maxOffset = if (zoneSearchRadius > SMALL_MAX_ZONE_RADIUS) LARGE_MAX_OFFSET else SMALL_MAX_OFFSET
        for (x in startX..<endX) {
            for (z in startZ..<endZ) {
                val npcs = this.zoneIndexStorage.get(level, x, z) ?: continue
                for (k in 0..<npcs.size) {
                    val index = npcs[k].toInt() and NPC_INFO_CAPACITY
                    if (index == NPC_INFO_CAPACITY) {
                        break
                    }
                    val avatar = repository.getOrNull(index) ?: continue
                    if (avatar.details.inaccessible) {
                        continue
                    }
                    if (checkDistance &&
                        !worldEntityInfo.isVisibleInRoot(
                            center,
                            avatar.details.currentCoord,
                            max(renderDistance, avatar.details.renderDistance),
                            avatar.size,
                            maxOffset,
                        )
                    ) {
                        continue
                    }
                    if (avatar.details.specific && !isSpecific(index)) {
                        continue
                    }
                    if (filter != null && !filter.accept(localPlayerIndex, index)) {
                        continue
                    }
                    val weight =
                        if (RSProtFlags.npcInfoPreferClosestNpcs) {
                            val coord = avatar.details.currentCoord
                            val dx = center.x.toLong() - coord.x
                            val dz = center.z.toLong() - coord.z
                            -(((dx * dx + dz * dz) shl 16) + index.toLong())
                        } else if (membership.contains(index)) {
                            1L
                        } else {
                            0L
                        }
                    if (avatar.details.priorityBitcode and AVATAR_NORMAL_PRIORITY_FLAG != 0) {
                        normalPriorityTopKArray.offer(index, weight)
                    } else {
                        lowPriorityTopKArray.offer(index, weight)
                    }
                }
            }
        }
    }

    private fun rebuildPriorities(
        details: NpcInfoWorldDetails,
        membership: NpcMembership,
    ) {
        details.clearPriorities()
        for (i in 0..<details.highResolutionNpcIndexCount) {
            val index = details.highResolutionNpcIndices[i].toInt()
            membership.retain(index)
            val avatar = repository.getOrNull(index) ?: continue
            details.incrementPriority(
                i,
                avatar.details.priorityBitcode and AVATAR_NORMAL_PRIORITY_FLAG == 0,
            )
        }
    }

    private fun processLowResolution(
        details: NpcInfoWorldDetails,
        buffer: BitBuf,
    ) {
        val worldEntityInfo = checkNotNull(this.worldEntityInfo) { "World entity info is null" }
        val world = worldEntityInfo.getAvatar(details.worldId) ?: return
        val largeDistance = max(world.sizeX, world.sizeZ) > 3
        if (largeDistance) {
            details.largeUpdate = true
        }
        val level =
            if (worldEntityInfo.getWorldEntity(localPlayerCurrentCoord) == details.worldId) {
                localPlayerCurrentCoord.level
            } else {
                world.activeLevel
            }
        val origin = CoordGrid(level, world.southWestZoneX shl 3, world.southWestZoneZ shl 3)
        processSelectedLowResolution(details, buffer, origin, largeDistance)
    }

    private fun processRootWorldLowResolution(
        details: NpcInfoWorldDetails,
        buffer: BitBuf,
        zoneSearchRadius: Int,
    ) {
        val worldEntityInfo =
            checkNotNull(this.worldEntityInfo) {
                "World entity info is null"
            }
        val origin = worldEntityInfo.getCoordGridInRootWorld(localPlayerCurrentCoord)
        val largeDistance = zoneSearchRadius > SMALL_MAX_ZONE_RADIUS
        if (largeDistance) {
            details.largeUpdate = true
        }
        processSelectedLowResolution(details, buffer, origin, largeDistance)
    }

    private fun processSelectedLowResolution(
        details: NpcInfoWorldDetails,
        buffer: BitBuf,
        origin: CoordGrid,
        largeDistance: Boolean,
    ) {
        val encoder = lowResolutionToHighResolutionEncoders[oldSchoolClientType]
        processSelectedLowResolution(details, buffer, encoder, origin, largeDistance, normalPriorityTopKArray)
        processSelectedLowResolution(details, buffer, encoder, origin, largeDistance, lowPriorityTopKArray)
    }

    private fun processSelectedLowResolution(
        details: NpcInfoWorldDetails,
        buffer: BitBuf,
        encoder: NpcResolutionChangeEncoder,
        origin: CoordGrid,
        largeDistance: Boolean,
        topKArray: UnsortedTopKArray,
    ) {
        val membership = NpcMembership.current()
        for (k in 0..<topKArray.size) {
            val index = topKArray.indices[k]
            if (membership.contains(index)) {
                continue
            }
            val avatar = repository.getOrNull(index) ?: continue
            membership.retain(index)
            val i = details.highResolutionNpcIndexCount++
            details.incrementPriority(
                i,
                avatar.details.priorityBitcode and AVATAR_NORMAL_PRIORITY_FLAG == 0,
            )
            details.highResolutionNpcIndices[i] = index.toUShort()
            val observerFlags = avatar.extendedInfo.getLowToHighResChangeExtendedInfoFlags()
            if (observerFlags != 0) {
                details.observerExtendedInfoFlags.addFlag(details.extendedInfoCount, observerFlags)
            }
            val extendedInfo = (avatar.extendedInfo.flags or observerFlags) != 0
            if (extendedInfo) {
                details.extendedInfoIndices[details.extendedInfoCount++] = index.toUShort()
            }
            encoder.encode(
                buffer,
                avatar.details,
                extendedInfo,
                origin,
                largeDistance,
                NpcInfoProtocol.cycleCount,
            )
        }
    }

    private fun isSelected(avatar: NpcAvatar): Boolean {
        return NpcMembership.current().selected(
            avatar.details.index,
            avatar.details.priorityBitcode and AVATAR_NORMAL_PRIORITY_FLAG != 0,
        )
    }

    /**
     * This function allocates a new clean world details object,
     * as on reconnect, all existing npc info state is lost.
     * This function should be called on the old npc info object
     * whenever a reconnect occurs.
     */
    public fun onReconnect() {
        checkCommunicationThread()
        if (isDestroyed()) return
        releaseAllWorlds()
        reconnected = true
        // Restore the root world by polling a new one
        val details = detailsStorage.poll(ROOT_WORLD)
        this.details[ROOT_WORLD] = details
        activeWorlds.add(details)
    }

    override fun onAlloc(
        index: Int,
        oldSchoolClientType: OldSchoolClientType,
        info: WorldEntityInfo?,
    ) {
        checkCommunicationThread()
        this.localPlayerIndex = index
        this.oldSchoolClientType = oldSchoolClientType
        this.renderDistance = DEFAULT_DISTANCE
        this.localPlayerCurrentCoord = CoordGrid.INVALID
        this.localPlayerLastCoord = localPlayerCurrentCoord
        if (info != null) {
            this.worldEntityInfo = info
        }
        // There is always a root world!
        details[ROOT_WORLD] = detailsStorage.poll(ROOT_WORLD).also { activeWorlds.add(it) }
    }

    override fun onDealloc() {
        checkCommunicationThread()
        this.worldEntityInfo = null
        releaseAllWorlds()
    }

    private fun releaseAllWorlds() {
        activeWorlds.clear()
        for (index in this.details.indices) {
            val details = this.details[index] ?: continue
            releaseObservers(details)
            detailsStorage.push(details)
            this.details[index] = null
        }
    }

    private fun releaseObservers(details: NpcInfoWorldDetails) {
        // Packet construction can fail before deferred additions have been registered.
        val registeredCount = minOf(details.highResolutionNpcIndexCount, details.pendingObserverIndex)
        for (i in 0..<registeredCount) {
            val npcIndex = details.highResolutionNpcIndices[i].toInt()
            val avatar = repository.getOrNull(npcIndex) ?: continue
            avatar.removeObserver(localPlayerIndex)
        }
    }

    public companion object {
        /**
         * The root world id, tracking the primary game map.
         */
        public const val ROOT_WORLD: Int = 0

        /**
         * The maximum number of dynamic world entities that can exist.
         */
        private const val WORLD_ENTITY_CAPACITY: Int = 2048

        /**
         * The default capacity of the backing byte buffer into which all npc info is written.
         */
        private const val BUF_CAPACITY: Int = 40_000

        /**
         * The default render distance for npcs.
         */
        private const val DEFAULT_DISTANCE: Int = 15

        // NPC info encodes signed offsets in 6 or 8 bits.
        private const val SMALL_MAX_OFFSET: Int = 31
        private const val LARGE_MAX_OFFSET: Int = 127
        private const val SMALL_MAX_ZONE_RADIUS: Int = SMALL_MAX_OFFSET shr 3

        /**
         * The default number of zones around the player's position to search for NPCs.
         * A radius of 3 implies it will search for entities that are up to at least 24 tiles away,
         * with the most being 31 tiles away (depending on player's positioning within their zone).
         */
        private const val DEFAULT_ZONE_SEARCH_RADIUS: Int = 3

        /**
         * The maximum number of high resolution NPCs that the client supports, limited by the
         * client's array of extended info updates being a size-149 int array.
         * Starting with revision 229, on Java clients, the limit is 149, and OSRS
         * does indeed only send 149 at most - tested via toy cats. On native, the limit
         * is still 250.
         */
        private const val MAX_HIGH_RESOLUTION_NPCS: Int = 149

        /**
         * The terminator value used to indicate that no NPC is here.
         */
        private const val NPC_INDEX_TERMINATOR: UShort = 0xFFFFu

        /**
         * Maximum unsigned short constant, the capacity of the npc info protocol.
         */
        private const val NPC_INFO_CAPACITY = 0xFFFF

        /**
         * The priority flag for normal priority NPCs.
         */
        private const val AVATAR_NORMAL_PRIORITY_FLAG: Int = 0x1

        private val logger = InlineLogger()
    }
}
