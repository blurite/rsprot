package net.rsprot.protocol.game.outgoing.info.playerinfo

import com.github.michaelbull.logging.InlineLogger
import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufAllocator
import net.rsprot.buffer.bitbuffer.BitBuf
import net.rsprot.buffer.bitbuffer.UnsafeLongBackedBitBuf
import net.rsprot.buffer.bitbuffer.toBitBuf
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.game.outgoing.info.AvatarPriority
import net.rsprot.protocol.game.outgoing.info.ByteBufRecycler
import net.rsprot.protocol.game.outgoing.info.ObserverExtendedInfoFlags
import net.rsprot.protocol.game.outgoing.info.StablePackets
import net.rsprot.protocol.game.outgoing.info.exceptions.InfoProcessException
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerInfoProtocol.Companion.PROTOCOL_CAPACITY
import net.rsprot.protocol.game.outgoing.info.playerinfo.util.CellOpcodes
import net.rsprot.protocol.game.outgoing.info.util.Avatar
import net.rsprot.protocol.game.outgoing.info.util.PacketResult
import net.rsprot.protocol.game.outgoing.info.util.ReferencePooledObject
import net.rsprot.protocol.game.outgoing.info.worldentityinfo.WorldEntityInfo
import net.rsprot.protocol.internal.checkCommunicationThread
import net.rsprot.protocol.internal.game.outgoing.info.CoordGrid
import net.rsprot.protocol.update.UpdateBatch
import java.nio.ByteBuffer
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract
import kotlin.math.abs

/**
 * An implementation of the player info packet.
 * This class is responsible for tracking and building the packets each cycle.
 * This class utilizes [ReferencePooledObject], meaning instances of it will be pooled
 * and re-used as needed, as the data stored within them is relatively memory-heavy.
 *
 * @param protocol the repository of all the [PlayerInfo] objects,
 * as well as a source global information about everyone in the game.
 * As the packet is responsible for tracking everyone in the game,
 * we need to provide access to this.
 * @param localIndex the index of this local player. The index corresponds to the player's slot
 * in the world. The index will not change throughout the lifespan of a player,
 * but can change within allocations in the reference pool.
 * @param allocator the [ByteBuf] allocator responsible for allocating the primary buffer
 * the is written out to the pipeline, as well as any intermediate buffers used by extended
 * info blocks. The allocator should ideally be pooled, as we acquire a new instance with each
 * cycle. This is because there isn't necessarily a guarantee that Netty threads have fully
 * written the information out to the network by the time the next cycle comes along and starts
 * writing into this buffer. A direct implementation is also preferred, as this avoids unnecessary
 * copying from and to the heap.
 * @param oldSchoolClientType the client on which the player is logging into. This is utilized
 * to determine what encoders to use for extended info blocks.
 */
@Suppress("DuplicatedCode", "ReplaceUntilWithRangeUntil", "MemberVisibilityCanBePrivate", "EmptyRange")
public class PlayerInfo internal constructor(
    private val protocol: PlayerInfoProtocol,
    internal var localIndex: Int,
    internal val allocator: ByteBufAllocator,
    private var oldSchoolClientType: OldSchoolClientType,
    public val avatar: PlayerAvatar,
    private val recycler: ByteBufRecycler,
    private val globalLowResolutionPositionRepository: GlobalLowResolutionPositionRepository,
    private var worldEntityInfo: WorldEntityInfo?,
) : ReferencePooledObject<WorldEntityInfo> {
    internal fun residentView(
        input: java.nio.IntBuffer,
        at: Int,
    ): Boolean {
        val world = worldEntityInfo ?: return false
        if (oldSchoolClientType != OldSchoolClientType.DESKTOP || observerExtendedInfoFlags.dirty ||
            highResolutionCount == 0 || lowResolutionCount != PROTOCOL_CAPACITY - 1 - highResolutionCount ||
            avatar.lastCoord.invalid() || avatar.currentCoord.invalid() ||
            avatar.allocateCycle == PlayerInfoProtocol.cycleCount
        ) {
            return false
        }
        var priority = 0
        for (i in highPriorityPlayers.indices) {
            val high = highResolutionPlayers[i]
            // Login and reconnect can invalidate tracking between successful submissions.
            if (high and highResolutionExtendedInfoTrackedPlayers[i] != high) return false
            val bits = highPriorityPlayers[i]
            if (bits == 0L) continue
            if (priority != 0 || bits.countOneBits() != 1) return false
            priority = i * 64 + bits.countTrailingZeroBits()
        }
        val area = world.rootBuildArea
        val x = area.zoneX shl 3
        val z = area.zoneZ shl 3
        val maxX = x + area.widthInZones * 8 - 3
        val maxZ = z + area.heightInZones * 8 - 3
        if (maxX !in 0..32767 || maxZ !in 0..32767) return false
        val visibility =
            if (avatar.hidden) {
                0
            } else if (avatar.priority == AvatarPriority.NORMAL) {
                1
            } else {
                2
            }
        input.put(at + 3, visibility or (priority shl 8))
        input.put(at + 8, (x + 1) or ((z + 1) shl 16))
        input.put(at + 9, maxX or (maxZ shl 16))
        input.put(at + 10, avatar.nextRange(highResolutionCount))
        input.put(at + 11, avatar.preferredResizeRange)
        return true
    }

    internal fun residentOrigin(): CoordGrid =
        checkNotNull(
            worldEntityInfo,
        ).getCoordGridInRootWorld(avatar.currentCoord)

    internal fun seesInstance(
        target: CoordGrid,
        worldId: Int,
    ): Boolean {
        val world = checkNotNull(worldEntityInfo)
        return world.isVisible(avatar.currentCoord, resolveWorldEntityIndex(), target, worldId, 0)
    }

    internal fun seedResident(seed: java.nio.IntBuffer) {
        val base = (localIndex - 1) * PROTOCOL_CAPACITY
        val versions = avatar.extendedInfo.otherAppearanceChangeCycles
        for (index in versions.indices) {
            val high = (highResolutionPlayers[index ushr 6] ushr index).toInt() and 1
            val quiet = (stationary[index ushr 6] ushr index).toInt() and 1
            seed.put(base + index, ((versions[index] + 1) shl 2) or (quiet shl 1) or high)
        }
    }

    internal fun publishResident(
        output: UpdateBatch.MappedPackets,
        versions: IntArray,
        changed: LongArray,
    ) {
        avatar.resize(highResolutionCount)
        avatar.extendedInfo.observedChatStorage.reset()
        buffer = output.residentPacket(localIndex)
        // The device publishes only changed bitmaps. Keep these authoritative even
        // when the server never requests the ordered list between resident ticks.
        residentPublished = true
        val changes = output.playerChanges(localIndex)
        var quiet = output.stationaryChanges(localIndex)
        if (changes or quiet != 0) indicesDirty = true
        if (changes != 0) {
            highResolutionCount = output.count(localIndex)
            lowResolutionCount = PROTOCOL_CAPACITY - 1 - highResolutionCount
        }
        while (quiet != 0) {
            val word = quiet.countTrailingZeroBits()
            stationary[word] = output.stationary(localIndex, word)
            quiet = quiet and (quiet - 1)
        }
        if (changes == 0) return
        val cycles = avatar.extendedInfo.otherAppearanceChangeCycles
        var pending = changes
        while (pending != 0) {
            val word = pending.countTrailingZeroBits()
            pending = pending and (pending - 1)
            val prior = highResolutionPlayers[word]
            val high = output.playerBits(localIndex, word)
            if (high != prior) {
                highResolutionPlayers[word] = high
                highResolutionExtendedInfoTrackedPlayers[word] = high
            }
            var stale = high and (prior.inv() or changed[word])
            while (stale != 0L) {
                val id = word * 64 + stale.countTrailingZeroBits()
                if (versions[id] != -1) cycles[id] = versions[id]
                stale = stale and (stale - 1)
            }
        }
    }

    internal fun matchesCell(
        owners: IntArray,
        key: Int,
        count: Int,
        min: CoordGrid,
        max: CoordGrid,
    ): Boolean {
        if (oldSchoolClientType != OldSchoolClientType.DESKTOP || count > 256 || count != highResolutionCount ||
            lowResolutionCount != PROTOCOL_CAPACITY - 1 - count || !avatar.stableRange(count) ||
            observerExtendedInfoFlags.dirty || movementWidth > 30
        ) {
            return false
        }
        val world = worldEntityInfo ?: return false
        if (!world.isVisible(avatar.currentCoord, ROOT_WORLD, min, ROOT_WORLD, 15) ||
            !world.isVisible(avatar.currentCoord, ROOT_WORLD, max, ROOT_WORLD, 15)
        ) {
            return false
        }
        for (w in highResolutionPlayers.indices) {
            val high = highResolutionPlayers[w]
            if (high and highResolutionExtendedInfoTrackedPlayers[w] != high) return false
            val expected = if (w == 0) -2L else -1L
            if ((high or stationary[w]) != expected) return false
        }
        ensureIndices()
        for (i in 0 until count) {
            if (owners[highResolutionIndices[i].toInt() and INDEX_MASK] != key) return false
        }
        return true
    }

    internal fun templateWidth(): Int =
        if (highResMovementBuffer == null && avatar.extendedInfo.flags == 0) 0 else movementWidth + 2

    internal fun templateCode(): Int =
        ((if (avatar.extendedInfo.flags != 0) 3 else 2) shl movementWidth) or movementCode.toInt()

    internal fun writeList(scene: StablePackets) {
        scene.list(highResolutionIndices, highResolutionCount, localIndex, false, avatar.extendedInfo.hasHits())
    }

    internal fun publishStable(
        scene: StablePackets,
        packet: ByteBuffer,
    ) {
        allocBuffer(packet.remaining()).writeBytes(packet)
        finishStable(scene)
    }

    internal fun publishMapped(
        scene: StablePackets,
        packet: ByteBuf,
    ) {
        buffer = packet
        finishStable(scene)
    }

    private fun finishStable(scene: StablePackets) {
        avatar.resize(highResolutionCount)
        for (w in nextStationary.indices) {
            nextStationary[w] = highResolutionPlayers[w].inv() or scene.quiet[w]
        }
        nextStationary[0] = nextStationary[0] and -2L
        for (i in 0 until highResolutionCount) {
            val id = highResolutionIndices[i].toInt() and INDEX_MASK
            val version = scene.appearances[id]
            if (version != -1) avatar.extendedInfo.recordAppearance(id, version)
        }
    }

    // Snapshot before either high pass. A removal cannot be re-added in the same tick.
    private val previousHigh = LongArray(PROTOCOL_CAPACITY ushr 6)
    private val candidates = LongArray(PROTOCOL_CAPACITY ushr 6)

    /**
     * The number of players in low resolution according to the protocol.
     */
    private var lowResolutionCount: Int = 0

    /**
     * The tracked high resolution players by their indices.
     * If a player enters our high resolution, the bit at their index is set to true.
     * We do not need to use references to players as we can then refer to the [PlayerInfoRepository]
     * to find the actual [PlayerInfo] implementation.
     */
    private val highResolutionPlayers: LongArray = LongArray(PROTOCOL_CAPACITY ushr 6)

    /**
     * High resolution indices are tracked together with [highResolutionCount].
     * Whenever an external player enters the high resolution view, their index
     * is added into this [highResolutionIndices] array, and the [highResolutionCount]
     * is incremented by one.
     * At the end of each cycle, the [highResolutionIndices] are rebuilt to sort the indices.
     */
    private val highResolutionIndices: ShortArray = ShortArray(PROTOCOL_CAPACITY)
    private var indicesDirty = false
    private var residentPublished = false

    private fun ensureIndices() {
        if (!indicesDirty) return
        rebuildIndices()
    }

    private fun rebuildIndices() {
        indicesDirty = false
        highResolutionCount = 0
        for (word in highResolutionPlayers.indices) {
            val quiet = stationary[word]
            var members = highResolutionPlayers[word]
            while (members != 0L) {
                val bit = members.countTrailingZeroBits()
                val flag = ((quiet ushr bit).toInt() and 1) shl STATIONARY_INDEX_SHIFT
                highResolutionIndices[highResolutionCount++] = ((word shl 6) or bit or flag).toShort()
                members = members and (members - 1)
            }
        }
        lowResolutionCount = PROTOCOL_CAPACITY - 1 - highResolutionCount
    }

    /**
     * A bitset of high resolution players for whom we have written extended info.
     * In the case of someone being added to high resolution, but due to our buffer being too
     * full to actually write their extended info, we need to try again the next tick (and so on)
     * until we finally succeed in synchronizing them. Without this, one could end up with invisible
     * players.
     */
    private val highResolutionExtendedInfoTrackedPlayers: LongArray = LongArray(PROTOCOL_CAPACITY ushr 6)

    /**
     * The number of players in high resolution according to the protocol.
     */
    private var highResolutionCount: Int = 0

    /**
     * The extended info indices contain pointers to all the players for whom we need to
     * write an extended info block. We do this rather than directly writing them as this
     * improves CPU cache locality and allows us to batch extended info blocks together.
     */
    private val extendedInfoIndices: ShortArray = ShortArray(PROTOCOL_CAPACITY)

    /**
     * The number of players for whom we need to write extended info blocks this cycle.
     */
    private var extendedInfoCount: Int = 0

    /**
     * A bitset of high priority players. These players will be rendered above typical crowd
     * when our resize range begins to decrement, as long as the given player is still within
     * the preferred resize range threshold.
     */
    private val highPriorityPlayers: LongArray = LongArray(PROTOCOL_CAPACITY ushr 6)

    /**
     * The flags indicating the status of the players in the previous and current cycles.
     * This is used to categorize players who are 'stationary', which implies they did not
     * move, nor did they have any extended info blocks written for them. By batching
     * players up this way, the protocol is able to skip a larger number of players
     * with each skip block, as players are far more likely to be in the same state
     * as they were in the last cycle.
     */
    private val stationary = LongArray(PROTOCOL_CAPACITY ushr 6)
    private val nextStationary = LongArray(PROTOCOL_CAPACITY ushr 6)

    /**
     * The observer info flags are used for us to track extended info blocks which weren't necessarily
     * flagged on the target player. This can happen during the transitioning from low resolution
     * to high resolution, in which case appearance, move speed and face pathingentity may be transmitted,
     * despite not having been flagged. Additionally, some extended info blocks, such as hits and tinting,
     * will sometimes be observer-dependent. This means each observer will receive a different variant
     * of the extended info buffer. A simple example of this is the red circle hitmark ironmen will
     * see on NPCs whenever they attack a NPC that has already received damage from another player.
     * Only the ironman will receive information about that hitmark in this case, and no one else.
     */
    internal val observerExtendedInfoFlags: ObserverExtendedInfoFlags = ObserverExtendedInfoFlags(PROTOCOL_CAPACITY)

    /**
     * High resolution bit buffers are cached to avoid small computations for each observer,
     * and it allows us to reduce the number of [BitBuf.pBits] calls, which are quite expensive.
     * This implementation will store all the information inside a 'long' primitive, as the maximum
     * data size will always fit in under 50 bits.
     */
    private var highResMovementBuffer: UnsafeLongBackedBitBuf? = null
    private var movementCode = 0L
    private var movementWidth = 2

    /**
     * The buffer into which all the information is written in this cycle.
     * It should be noted that this buffer is constantly changing, as we reallocate
     * a new buffer instance through the [allocator] each cycle. This is to ensure that
     * we do not start overwriting a buffer before it has been fully written into the pipeline.
     * Thus, a pooled [allocator] implementation should be preferred to avoid expensive re-allocations.
     */
    private var buffer: ByteBuf? = null

    /**
     * The exception that was caught during the processing of this player's playerinfo packet.
     * This exception will be propagated further during the [toPacketResult] function call,
     * allowing the server to handle it properly at a per-player basis.
     */
    @Volatile
    internal var exception: Exception? = null

    /**
     * The previous player info packet that was created.
     * We ensure that a server hasn't accidentally left a packet unwritten, which would
     * de-synchronize the client and cause errors.
     */
    internal var previousPacket: PlayerInfoV2Packet? = null

    /**
     * Returns the backing buffer for this cycle.
     * @throws IllegalStateException if the buffer has not been allocated yet.
     */
    @Throws(IllegalStateException::class)
    private fun backingBuffer(): ByteBuf = checkNotNull(buffer)

    override fun isDestroyed(): Boolean = this.exception != null

    /**
     * Sets the [otherPlayerAvatar] as high priority for us specifically.
     * This means that when our local player count gets to >= 250 players,
     * we will still keep that player rendered even if they are no longer within
     * the range that we can still see to. It does not, however, extend past the
     * preferred view range.
     * @param otherPlayerAvatar the avatar to mark as high priority in relation to us.
     */
    public fun setHighPriority(otherPlayerAvatar: PlayerAvatar) {
        if (isDestroyed()) return
        this.setHighPriority(otherPlayerAvatar.localPlayerIndex)
    }

    /**
     * Sets the [otherPlayerAvatar] back down to normal priority level, meaning
     * they will not get preferential treatment in relation to everyone else
     * at high populations, as described in [setHighPriority].
     * @param otherPlayerAvatar the avatar to mark back down to normal priority.
     */
    public fun setNormalPriority(otherPlayerAvatar: PlayerAvatar) {
        if (isDestroyed()) return
        this.unsetHighPriority(otherPlayerAvatar.localPlayerIndex)
    }

    /**
     * Gets all high priority players. This only applies to players marked as high
     * priority via [setHighPriority], and not avatars which have a global high
     * priority status.
     */
    public fun clearAllHighPriority() {
        if (isDestroyed()) return
        this.highPriorityPlayers.fill(0L)
    }

    /**
     * Checks whether the player avatar at the specified [index] is high priority.
     * @param index the index of the player to check.
     * @return whether the checked player is high priority.
     */
    private fun isHighPriority(index: Int): Boolean {
        val longIndex = index ushr 6
        val bit = 1L shl (index and 0x3F)
        return this.highPriorityPlayers[longIndex] and bit != 0L
    }

    /**
     * Sets the player at the specified [index] as high priority.
     * @param index the index of the player to mark as high priority.
     */
    private fun setHighPriority(index: Int) {
        val longIndex = index ushr 6
        val bit = 1L shl (index and 0x3F)
        val cur = this.highPriorityPlayers[longIndex]
        this.highPriorityPlayers[longIndex] = cur or bit
    }

    /**
     * Sets the player at the specified [index] as normal priority.
     * @param index the index of the player to mark as normal priority.
     */
    internal fun unsetHighPriority(index: Int) {
        val longIndex = index ushr 6
        val bit = 1L shl (index and 0x3F)
        val cur = this.highPriorityPlayers[longIndex]
        this.highPriorityPlayers[longIndex] = cur and bit.inv()
    }

    /**
     * Gets the avatars of all the players that have been marked as high priority
     * for us specifically. This does not include avatars which have a global high
     * priority.
     * @return an arraylist of all the avatars that are marked high priority to us.
     */
    public fun getHighPriorityAvatars(): List<PlayerAvatar> {
        if (isDestroyed()) return emptyList()
        val players = highPriorityPlayers
        val count = players.sumOf(Long::countOneBits)
        if (count == 0) return emptyList()
        val list = ArrayList<PlayerAvatar>(count)
        loop@ for (i in players.indices) {
            val bitpacked = players[i]
            if (bitpacked == 0L) continue
            val offset = i * Long.SIZE_BITS
            var index = -1
            while (true) {
                index = nextSetBit(index + 1, bitpacked)
                if (index == -1) continue@loop
                val avatar = protocol.getPlayerInfo(offset + index)?.avatar ?: continue
                list.add(avatar)
            }
        }
        return list
    }

    /**
     * Gets the index of the next set bit in the specified [long], starting from [index].
     * @param index the starting index to count the bits from, ignoring anything before that.
     * @param long the value to find the next set bit in
     * @return the index of the next set bit (value 0-63), or -1 if there are no more bits set
     * after [index].
     */
    private fun nextSetBit(
        index: Int,
        long: Long,
    ): Int {
        val remaining = long and (-1L shl index)
        if (remaining == 0L) return -1
        return remaining.countTrailingZeroBits()
    }

    /**
     * Gets the high resolution indices in a new arraylist of integers.
     * The list is initialized to an initial capacity equal to the high resolution player index count.
     * @return the newly created arraylist of indices
     */
    public fun getHighResolutionIndices(): ArrayList<Int> {
        checkCommunicationThread()
        if (isDestroyed()) return ArrayList(0)
        val collection = ArrayList<Int>(highResolutionCount)
        ensureIndices()
        for (i in 0..<highResolutionCount) {
            val index = highResolutionIndices[i].toInt() and INDEX_MASK
            collection.add(index)
        }
        return collection
    }

    /**
     * Appends the high resolution indices to the provided [collection]. This can be used to determine which players the
     * player is currently seeing in the client.
     * @param collection the mutable collection of integer indices to append the indices into.
     * @return the provided [collection] to chaining.
     */
    public fun <T> appendHighResolutionIndices(collection: T): T where T : MutableCollection<Int> {
        checkCommunicationThread()
        if (isDestroyed()) return collection
        ensureIndices()
        for (i in 0..<highResolutionCount) {
            val index = highResolutionIndices[i].toInt() and INDEX_MASK
            collection.add(index)
        }
        return collection
    }

    @Suppress("NOTHING_TO_INLINE")
    @JvmSynthetic
    public inline fun internalPacketResult(): PacketResult<PlayerInfoV2Packet> {
        return toPacketResult()
    }

    /**
     * Turns the previously-computed player info into a packet instance
     * which can be flushed to the client, or an exception if one was thrown while
     * building the packet.
     * @return the player info packet instance in a [PacketResult].
     */
    @PublishedApi
    internal fun toPacketResult(): PacketResult<PlayerInfoV2Packet> {
        val exception = this.exception
        if (exception != null) {
            return PacketResult.failure(
                InfoProcessException(
                    "Exception occurred during player info processing for index $localIndex",
                    exception,
                ),
            )
        }
        val previousPacket =
            previousPacket
                ?: return PacketResult.failure(
                    IllegalStateException("Previous packet not available."),
                )
        return PacketResult.success(previousPacket)
    }

    /**
     * Updates the current known coordinate of the given [Avatar].
     * This function must be called on each avatar before player info is computed.
     * @param coordGrid the root world coordgrid of the player
     */
    @Throws(IllegalArgumentException::class)
    internal fun updateRootCoord(coordGrid: CoordGrid) {
        checkCommunicationThread()
        if (isDestroyed()) return
        this.avatar.updateCoord(coordGrid)
    }

    /**
     * Marks the player at index [index] as being in high resolution.
     * @param index the index of the player to mark as high resolution.
     */
    private fun setHighResolution(index: Int) {
        val longIndex = index ushr 6
        val bit = 1L shl (index and 0x3F)
        val cur = this.highResolutionPlayers[longIndex]
        this.highResolutionPlayers[longIndex] = cur or bit
    }

    /**
     * Marks the player at index [index] as being in low resolution.
     * @param index the index of the player to mark as low resolution.
     */
    private fun unsetHighResolution(index: Int) {
        val longIndex = index ushr 6
        val bit = 1L shl (index and 0x3F)
        val cur = this.highResolutionPlayers[longIndex]
        this.highResolutionPlayers[longIndex] = cur and bit.inv()
    }

    /**
     * Checks whether the player at [index] is currently among high resolution extended info players.
     * @param index the index of the player to check.
     */
    private fun isHighResolutionExtendedInfoTracked(index: Int): Boolean {
        val longIndex = index ushr 6
        val bit = 1L shl (index and 0x3F)
        return this.highResolutionExtendedInfoTrackedPlayers[longIndex] and bit != 0L
    }

    /**
     * Marks the player at index [index] as being in high resolution extended info.
     * @param index the index of the player to mark as high resolution.
     */
    private fun setHighResolutionExtendedInfoTracked(index: Int) {
        val longIndex = index ushr 6
        val bit = 1L shl (index and 0x3F)
        val cur = this.highResolutionExtendedInfoTrackedPlayers[longIndex]
        this.highResolutionExtendedInfoTrackedPlayers[longIndex] = cur or bit
    }

    /**
     * Marks the player at index [index] as being in low resolution extended info.
     * @param index the index of the player to mark as low resolution.
     */
    private fun unsetHighResolutionExtendedInfoTracked(index: Int) {
        val longIndex = index ushr 6
        val bit = 1L shl (index and 0x3F)
        val cur = this.highResolutionExtendedInfoTrackedPlayers[longIndex]
        this.highResolutionExtendedInfoTrackedPlayers[longIndex] = cur and bit.inv()
    }

    /**
     * Handles initializing absolute player positions.
     * @param byteBuf the buffer into which the information will be written.
     */
    public fun handleAbsolutePlayerPositions(byteBuf: ByteBuf) {
        checkCommunicationThread()
        if (isDestroyed()) return
        check(avatar.currentCoord != CoordGrid.INVALID) {
            "Avatar position must be updated via playerinfo#updateCoord before sending RebuildLogin/ReconnectOk."
        }
        byteBuf.toBitBuf().use { buffer ->
            buffer.pBits(30, avatar.currentCoord.packed)
            setHighResolution(localIndex)
            highResolutionIndices[highResolutionCount++] = localIndex.toShort()
            for (i in 1 until PROTOCOL_CAPACITY) {
                if (i == localIndex) {
                    continue
                }
                val lowResolutionPosition = protocol.getLowResolutionPosition(i)
                buffer.pBits(18, lowResolutionPosition.packed)
                lowResolutionCount++
            }
        }
        // Sync the coordinate delta here!
        // Meaning if a player info is sent afterwards, it will not re-send the delta
        // which often results in the coordinate being 2x'd at the client
        avatar.postUpdate()
    }

    /**
     * Resets any existing state.
     * Cached state should be re-assigned from the server as a result of this.
     */
    public fun onReconnect() {
        checkCommunicationThread()
        if (isDestroyed()) return
        buffer = null
        highResMovementBuffer = null
        previousPacket = null
        lowResolutionCount = 0
        indicesDirty = false
        residentPublished = false
        highResolutionIndices.fill(0)
        highResolutionCount = 0
        highResolutionPlayers.fill(0L)
        highResolutionExtendedInfoTrackedPlayers.fill(0L)
        extendedInfoCount = 0
        extendedInfoIndices.fill(0)
        stationary.fill(0)
        nextStationary.fill(0)
        observerExtendedInfoFlags.reset()
        avatar.postUpdate()
        avatar.extendedInfo.onReconnect()
    }

    /**
     * Ensures that the state has been correctly reset and a reconnect packet can continue.
     * @throws IllegalStateException if the state has not fully been cleaned up.
     */
    internal fun ensureReconnectCalled() {
        if (!isCleanState()) {
            throw IllegalStateException(
                "In order to use LoginResponse.ReconnectOk packet, " +
                    "playerinfo#onReconnect, npcInfo#onReconnect " +
                    "and worldEntityInfo#onReconnect must be called!",
            )
        }
    }

    /**
     * Checks whether all the info has been reset for this packet, ensuring that
     * a reconnect packet can successfully be initialized.
     * @return whether all the state has been reset.
     */
    private fun isCleanState(): Boolean =
        buffer == null &&
            highResMovementBuffer == null &&
            lowResolutionCount == 0 &&
            highResolutionCount == 0 &&
            extendedInfoCount == 0

    /**
     * Precalculates all the bitcodes for this player, for high-resolution updates.
     * This function will be thread-safe relative to other players and can be calculated concurrently for all players.
     */
    internal fun prepareBitcodes() {
        this.avatar.extendedInfo.observedChatStorage
            .reset()
        val movement = prepareHighResMovement()
        highResMovementBuffer = movement
        movementWidth = movement?.readableBits() ?: 2
        movementCode = movement?.gBitsLong(movement.readerIndex(), movementWidth) ?: 0L
    }

    /**
     * Pre-computes extended info blocks for this player. Only extended info blocks
     * which were flagged during this cycle will be pre-computed, with any on-demand
     * extended info blocks excluded in pre-computations altogether.
     */
    internal fun precomputeExtendedInfo() {
        avatar.extendedInfo.precompute()
    }

    /**
     * Writes the extended info blocks of everyone who were marked
     * during [pBitcodes] to the [buffer]. This will utilize fast native memory copying for any
     * pre-computed extended info blocks. For any observer-dependent info blocks,
     * a new [ByteBuf] instance is allocated from the [allocator], which is then written
     * the information, followed by a fast native copy, which is further followed by releasing
     * this temporary buffer back. As mentioned before, it is highly suggested to use a pooled
     * implementation of the [allocator].
     * This function is thread-safe relative to other players and can be computed for all players
     * concurrently.
     */
    internal fun putExtendedInfo() {
        val jagBuffer = backingBuffer().toJagByteBuf()
        for (i in 0 until extendedInfoCount) {
            val index = extendedInfoIndices[i].toInt()
            val other = protocol.getPlayerInfo(index)
            // If other is null at this point, it means it was destroyed mid-processing at an earlier
            // stage. In order to avoid the issue escalating further by throwing errors for every player
            // that was in vicinity of the player that got destroyed, we simply write no-mask-update,
            // even though a mask update was requested at an earlier stage.
            // The next game tick, the player will be removed as the info is null, which is one of
            // the conditions for removing another player from tracking.
            if (other == null) {
                jagBuffer.p1(0)
                continue
            }
            val observerFlag = observerExtendedInfoFlags.getFlag(index)
            val isHighResolutionTracked = isHighResolutionExtendedInfoTracked(index)
            val tracked =
                other.avatar.extendedInfo.pExtendedInfo(
                    oldSchoolClientType,
                    jagBuffer,
                    observerFlag,
                    avatar.extendedInfo,
                    extendedInfoCount - i,
                    !isHighResolutionTracked,
                )
            if (!isHighResolutionTracked && tracked) {
                setHighResolutionExtendedInfoTracked(index)
            }
        }
    }

    /**
     * Writes to the actual buffers the prepared bitcodes and extended information.
     * This function will be thread-safe relative to other players and can be calculated concurrently for all players.
     */
    internal fun pBitcodes(batch: UpdateBatch) {
        avatar.resize(highResolutionCount)
        val worldEntityInfo =
            checkNotNull(this.worldEntityInfo) {
                "World entity info is null"
            }
        val sourceCoord = avatar.currentCoord
        val sourceWorldIndex = protocol.getWorldEntityIndex(localIndex)
        val buffer = allocBuffer()
        highResolutionPlayers.copyInto(previousHigh)
        val radius =
            if (sourceWorldIndex == WorldEntityInfo.ROOT_WORLD) {
                maxOf(avatar.resizeRange, avatar.preferredResizeRange)
            } else {
                Int.MAX_VALUE
            }
        protocol.candidates.query(sourceCoord.x, sourceCoord.z, sourceCoord.level, radius, candidates)
        val bitBuf = batch.writer(buffer)
        bitBuf.use { processHighResolution(worldEntityInfo, sourceCoord, sourceWorldIndex, it, skipStationary = true) }
        bitBuf.use { processHighResolution(worldEntityInfo, sourceCoord, sourceWorldIndex, it, skipStationary = false) }
        bitBuf.use { processLowResolution(worldEntityInfo, sourceCoord, sourceWorldIndex, it, skipStationary = false) }
        bitBuf.use { processLowResolution(worldEntityInfo, sourceCoord, sourceWorldIndex, it, skipStationary = true) }
    }

    /**
     * Processes low resolution updates for all the players who are currently
     * in our low resolution view.
     * @param buffer the buffer into which to write the bitcodes regarding each player.
     * @param skipStationary whether to skip any players who were marked as stationary last cycle.
     */
    private fun processLowResolution(
        worldEntityInfo: WorldEntityInfo,
        sourceCoord: CoordGrid,
        sourceWorldIndex: Int,
        buffer: BitBuf,
        skipStationary: Boolean,
    ) {
        var skips = -1
        if (lowResolutionCount == 0) return
        for (word in previousHigh.indices) {
            val pass = if (skipStationary) stationary[word].inv() else stationary[word]
            var remaining = pass and previousHigh[word].inv()
            if (word == 0) remaining = remaining and -2L
            if (remaining == 0L) continue
            // All low slots become stationary unless they transmit a coarse movement.
            var quiet = remaining
            var pending = remaining and candidates[word]
            while (pending != 0L) {
                val bit = pending and -pending
                pending = pending and (pending - 1)
                val index = (word shl 6) + bit.countTrailingZeroBits()
                val other = protocol.getPlayerInfo(index)
                val movement = globalLowResolutionPositionRepository.getBuffer(index)
                val visible = shouldMoveToHighResolution(worldEntityInfo, sourceCoord, sourceWorldIndex, other)
                if (!visible && movement == null) continue
                skips += (remaining and (bit - 1)).countOneBits()
                remaining = remaining and (bit or (bit - 1)).inv()
                if (skips > -1) {
                    pStationary(buffer, skips)
                    skips = -1
                }
                if (visible) {
                    pLowResToHighRes(buffer, checkNotNull(other))
                } else {
                    quiet = quiet and bit.inv()
                    buffer.pBits(1, 1)
                    buffer.pBits(checkNotNull(movement))
                }
            }
            skips += remaining.countOneBits()
            nextStationary[word] = nextStationary[word] or quiet
        }
        if (skips > -1) {
            pStationary(buffer, skips)
        }
    }

    /**
     * Writes a transition from low resolution to high resolution for the given player.
     * @param buffer the buffer into which to write the transition.
     * @param other the player who is being moved from low resolution to high resolution.
     */
    private fun pLowResToHighRes(
        buffer: BitBuf,
        other: PlayerInfo,
    ) {
        val index = other.localIndex
        // The above one-liner pBits is equal to this comment:
        // buffer.pBits(1, 1)
        // buffer.pBits(2, 0)
        buffer.pBits(3, 1 shl 2)
        val lowResBuf = globalLowResolutionPositionRepository.getBuffer(index)
        if (lowResBuf != null) {
            buffer.pBits(1, 1)
            buffer.pBits(lowResBuf)
        } else {
            buffer.pBits(1, 0)
        }
        val (_, x, z) = other.avatar.currentCoord

        buffer.pBits(13, x)
        buffer.pBits(13, z)

        // Get a flags of all the extended info blocks that are 'outdated' to us and must be sent again.
        val extraFlags =
            other.avatar.extendedInfo.getLowToHighResChangeExtendedInfoFlags(
                avatar.extendedInfo,
                oldSchoolClientType,
            )
        // Mark those flags as observer-dependent.
        observerExtendedInfoFlags.addFlag(index, extraFlags)
        setHighResolution(index)
        val flag = other.avatar.extendedInfo.flags or observerExtendedInfoFlags.getFlag(index)
        val hasExtendedInfoBlock = flag != 0
        if (hasExtendedInfoBlock) {
            extendedInfoIndices[extendedInfoCount++] = index.toShort()
            buffer.pBits(1, 1)
        } else {
            setHighResolutionExtendedInfoTracked(index)
            buffer.pBits(1, 0)
        }
    }

    /**
     * Processes high resolution updates for all the players who are currently
     * in our high resolution view.
     * @param buffer the buffer into which to write the bitcodes regarding each player.
     * @param skipStationary whether to skip any players who were marked as stationary last cycle.
     */
    private fun processHighResolution(
        worldEntityInfo: WorldEntityInfo,
        sourceCoord: CoordGrid,
        sourceWorldIndex: Int,
        buffer: BitBuf,
        skipStationary: Boolean,
    ) {
        ensureIndices()
        var skips = -1
        for (i in 0 until highResolutionCount) {
            val packedIndex = highResolutionIndices[i].toInt()
            val index = packedIndex and INDEX_MASK
            val wasStationary = packedIndex < 0
            if (skipStationary == wasStationary) {
                continue
            }
            val other = protocol.getPlayerInfo(index)
            if (!shouldStayInHighResolution(worldEntityInfo, sourceCoord, sourceWorldIndex, other)) {
                if (skips > -1) {
                    pStationary(buffer, skips)
                    skips = -1
                }
                pHighToLowResChange(buffer, index)
                continue
            }

            // If we still haven't tracked extended info for them, re-try
            if (!isHighResolutionExtendedInfoTracked(index)) {
                val extraFlags =
                    other.avatar.extendedInfo.getLowToHighResChangeExtendedInfoFlags(
                        avatar.extendedInfo,
                        oldSchoolClientType,
                    )
                observerExtendedInfoFlags.addFlag(index, extraFlags)
            }
            val flag = other.avatar.extendedInfo.flags or observerExtendedInfoFlags.getFlag(index)
            val hasExtendedInfoBlock = flag != 0
            if (!hasExtendedInfoBlock) {
                setHighResolutionExtendedInfoTracked(index)
            }
            val highResBuf = other.highResMovementBuffer
            val skipped = !hasExtendedInfoBlock && highResBuf == null
            if (!skipped) {
                if (skips > -1) {
                    pStationary(buffer, skips)
                    skips = -1
                }
                pHighRes(buffer, index, hasExtendedInfoBlock, other)
                continue
            }
            skips++
            val word = index ushr 6
            nextStationary[word] = nextStationary[word] or (1L shl index)
        }
        if (skips > -1) {
            pStationary(buffer, skips)
        }
    }

    /**
     * Writes the [count] of consecutive stationary players
     * using [run-length encoding](https://en.wikipedia.org/wiki/Run-length_encoding).
     * @param buffer the buffer into which to write the encoded count.
     * @param count the count of players that were skipped.
     * The actual number that is written will always be 1 less, as the client automatically
     * includes 1 in the total value through the presence of a stationary block in the first place.
     */
    internal fun pStationary(
        buffer: BitBuf,
        count: Int,
    ) {
        // The below code is a branchless variant of this:
        // buffer.pBits(1, 0)
        // when {
        //     count == 0 -> buffer.pBits(2, 0)
        //     count <= 0x1F -> {
        //         buffer.pBits(2, 1)
        //         buffer.pBits(5, count)
        //     }
        //     count <= 0xFF -> {
        //         buffer.pBits(2, 2)
        //         buffer.pBits(8, count)
        //     }
        //     else -> {
        //         buffer.pBits(2, 3)
        //         buffer.pBits(11, count)
        //     }
        // }
        //
        // The branching causes a significant (~15-20%) performance loss in the extreme
        // end-case benchmarks, so it's best to eliminate it.

        // (Special thanks to Greg for figuring out the magic below!)
        // Positive signum the bits proceeding the 1st, 5th and 8th bit to give a value 1 - 3 to
        // represent > 0, > 31 and > 255 respectively.
        val lowerBits = (-count ushr 31)
        val higherBits = (-(count shr 5) ushr 31) + (-(count shr 8) ushr 31)
        val bitCountOpcode = lowerBits + higherBits
        val valueBitCount = (lowerBits * 5) + (higherBits * 3)
        buffer.pBits(3 + valueBitCount, count or (bitCountOpcode shl valueBitCount))
    }

    /**
     * Writes high resolution information about a player into the [buffer].
     * @param buffer the buffer into which to write the bitcodes.
     * @param index the index of the player whose information we are writing.
     * @param extendedInfo whether this player also had extended info block changes.
     * @param other the avatar whose movement has already been encoded for this tick.
     */
    private fun pHighRes(
        buffer: BitBuf,
        index: Int,
        extendedInfo: Boolean,
        other: PlayerInfo,
    ) {
        if (extendedInfo) extendedInfoIndices[extendedInfoCount++] = index.toShort()
        val prefix = if (extendedInfo) 3L else 2L
        val width = other.movementWidth + 2
        val code = (prefix shl other.movementWidth) or other.movementCode
        if (width > 32) buffer.pBits(width - 32, (code ushr 32).toInt())
        buffer.pBits(minOf(width, 32), code.toInt())
    }

    /**
     * Writes a high resolution to low resolution change for the player.
     * @param buffer the buffer into which to write the bitcodes.
     * @param index the index of the player that is being moved to low resolution.
     */
    private fun pHighToLowResChange(
        buffer: BitBuf,
        index: Int,
    ) {
        unsetHighResolution(index)
        unsetHighResolutionExtendedInfoTracked(index)
        // The one-liner pBits is equal to the below comment:
        // buffer.pBits(1, 1)
        // buffer.pBits(1, 0)
        // buffer.pBits(2, 0)
        buffer.pBits(4, 1 shl 3)
        val lowResolutionMovementBuffer = globalLowResolutionPositionRepository.getBuffer(index)
        if (lowResolutionMovementBuffer != null) {
            buffer.pBits(1, 1)
            buffer.pBits(lowResolutionMovementBuffer)
        } else {
            buffer.pBits(1, 0)
        }
    }

    /**
     * Checks if [other] is visible to us considering our [PlayerAvatar.resizeRange].
     * This function utilizes experimental contracts to avoid an unnecessary null-check,
     * as if the function returns true, the parameter cannot ever be null.
     * @param other the player whom to check.
     * @return true if the other should be moved to low resolution.
     */
    @OptIn(ExperimentalContracts::class)
    private fun shouldStayInHighResolution(
        worldEntityInfo: WorldEntityInfo,
        sourceCoord: CoordGrid,
        sourceWorldIndex: Int,
        other: PlayerInfo?,
    ): Boolean {
        contract {
            returns(true) implies (other != null)
        }
        // If the avatar is no longer logged in, remove it
        if (other == null) {
            return false
        }
        // Do not add or remove local player
        if (other.localIndex == localIndex) {
            return true
        }
        if (other.avatar.hidden) {
            return false
        }
        // If the avatar was allocated on this cycle, ensure we remove (and potentially re-add later)
        // this avatar. This is due to someone logging out and another player taking the avatar the same
        // cycle - which would otherwise potentially go by unnoticed, with the client assuming nothing changed.
        if (other.avatar.allocateCycle == PlayerInfoProtocol.cycleCount) {
            return false
        }
        val otherCoordGrid = other.avatar.currentCoord
        val rangeToCheck =
            if (other.avatar.priority == AvatarPriority.NORMAL ||
                isHighPriority(other.avatar.localPlayerIndex)
            ) {
                this.avatar.preferredResizeRange
            } else {
                this.avatar.resizeRange
            }
        return rangeToCheck == Int.MAX_VALUE ||
            worldEntityInfo.isVisible(
                sourceCoord,
                sourceWorldIndex,
                otherCoordGrid,
                protocol.getWorldEntityIndex(other.localIndex),
                rangeToCheck,
            )
    }

    /**
     * Checks if [other] is visible to us considering our [PlayerAvatar.resizeRange].
     * This function utilizes experimental contracts to avoid an unnecessary null-check,
     * as if the function returns true, the parameter cannot ever be null.
     * @param other the player whom to check.
     * @return true if the other player should be moved to high resolution.
     */
    @OptIn(ExperimentalContracts::class)
    private fun shouldMoveToHighResolution(
        worldEntityInfo: WorldEntityInfo,
        sourceCoord: CoordGrid,
        sourceWorldIndex: Int,
        other: PlayerInfo?,
    ): Boolean {
        contract {
            returns(true) implies (other != null)
        }
        // If the avatar is no longer logged in, remove it
        if (other == null || other.localIndex == localIndex) {
            return false
        }
        if (other.avatar.hidden) {
            return false
        }
        val otherCoordGrid = other.avatar.currentCoord
        val rangeToCheck =
            if (other.avatar.priority == AvatarPriority.NORMAL ||
                isHighPriority(other.avatar.localPlayerIndex)
            ) {
                this.avatar.preferredResizeRange
            } else {
                this.avatar.resizeRange
            }
        return rangeToCheck == Int.MAX_VALUE ||
            worldEntityInfo.isVisible(
                sourceCoord,
                sourceWorldIndex,
                otherCoordGrid,
                protocol.getWorldEntityIndex(other.localIndex),
                rangeToCheck,
            )
    }

    /**
     * Resolves the world entity containing this player at its current coordinate.
     */
    internal fun resolveWorldEntityIndex(): Int =
        checkNotNull(worldEntityInfo) {
            "World entity info is null"
        }.getWorldEntity(avatar.currentCoord)

    /**
     * Allocates a new buffer, using the exact initial size when the packet is already assembled.
     * The old [buffer] will not be released, as that is the duty of the encoder class.
     */
    private fun allocBuffer(size: Int = BUF_CAPACITY): ByteBuf {
        // Acquire a new buffer with each cycle, in case the previous one isn't fully written out yet
        val buffer = allocator.buffer(size, BUF_CAPACITY)
        this.buffer = buffer
        recycler += buffer
        return buffer
    }

    /**
     * Reset any temporary properties from this cycle.
     */
    internal fun postUpdate() {
        this.avatar.postUpdate()
        avatar.extendedInfo.postUpdate()
        extendedInfoCount = 0
        if (residentPublished) {
            residentPublished = false
        } else {
            nextStationary.copyInto(stationary)
            nextStationary.fill(0L)
            rebuildIndices()
        }
        observerExtendedInfoFlags.reset()
        if (this.previousPacket?.isConsumed() == false) {
            logger.warn {
                "Previous player info packet was calculated but not sent out to the client for index $localIndex!"
            }
        }
        val packet = PlayerInfoV2Packet(backingBuffer())
        this.previousPacket = packet
    }

    /**
     * Resets all the primitive properties of this class which can be lazy-reset.
     * We utilize lazy resetting here as there's no guarantee that a given [PlayerInfo]
     * object will ever be re-used. Due to the nature of soft references, it is possible
     * for the garbage collector to collect it when it truly needs it. In order to reduce processing
     * time, we skip resetting these properties on de-allocation.
     * @param index the index of the new player who will be utilizing this player info object.
     * @param oldSchoolClientType the client the new player is utilizing.
     */
    override fun onAlloc(
        index: Int,
        oldSchoolClientType: OldSchoolClientType,
        info: WorldEntityInfo?,
    ) {
        this.localIndex = index
        avatar.localPlayerIndex = index
        avatar.extendedInfo.localIndex = index
        this.oldSchoolClientType = oldSchoolClientType
        avatar.reset()
        this.avatar.allocateCycle = PlayerInfoProtocol.cycleCount
        if (info != null) {
            this.worldEntityInfo = info
        }
        lowResolutionCount = 0
        indicesDirty = false
        residentPublished = false
        highResolutionIndices.fill(0)
        highResolutionCount = 0
        highResolutionPlayers.fill(0L)
        highResolutionExtendedInfoTrackedPlayers.fill(0L)
        highPriorityPlayers.fill(0L)
        extendedInfoCount = 0
        extendedInfoIndices.fill(0)
        stationary.fill(0)
        nextStationary.fill(0)
        observerExtendedInfoFlags.reset()
        buffer = null
        previousPacket = null
    }

    /**
     * Clears any references to temporary buffers on de-allocation, as we don't want these
     * to stick around for extended periods of time. Any primitive properties will remain untouched.
     */
    override fun onDealloc() {
        this.buffer = null
        this.previousPacket = null
        avatar.extendedInfo.reset()
        highResMovementBuffer = null
        this.worldEntityInfo = null
    }

    /**
     * Prepares the high resolution movement block by checking the player's absolute coordinate
     * differences.
     * @return unsafe long-backed bit buffer that encodes the information into a 'long' primitive,
     * rather than a real byte buffer, in order to reduce unnecessary computations.
     */
    private fun prepareHighResMovement(): UnsafeLongBackedBitBuf? {
        val oldCoord = avatar.lastCoord
        val newCoord = avatar.currentCoord
        if (oldCoord == newCoord) {
            return null
        }
        val buffer = UnsafeLongBackedBitBuf()
        val deltaX = newCoord.x - oldCoord.x
        val deltaZ = newCoord.z - oldCoord.z
        val deltaLevel = newCoord.level - oldCoord.level
        val absX = abs(deltaX)
        val absZ = abs(deltaZ)
        if (deltaLevel != 0 || absX > 2 || absZ > 2) {
            if (absX >= 16 || absZ >= 16) {
                pLargeTeleport(buffer, deltaX, deltaZ, deltaLevel)
            } else {
                pSmallTeleport(buffer, deltaX, deltaZ, deltaLevel)
            }
        } else if (absX == 2 || absZ == 2) {
            pRun(buffer, deltaX, deltaZ)
        } else {
            // Guaranteed to be walking here, as our 'oldCoord == newCoord' covers the stationary condition.
            pWalk(buffer, deltaX, deltaZ)
        }
        return buffer
    }

    /**
     * Writes a single cell movement bitcode.
     * @param buffer the buffer into which to write the bitcode.
     * @param deltaX the x-coordinate delta the player moved.
     * @param deltaZ the z-coordinate delta the player moved.
     * @throws ArrayIndexOutOfBoundsException if the provided deltas do not result in a
     * one-cell movement.
     */
    @Throws(ArrayIndexOutOfBoundsException::class)
    private fun pWalk(
        buffer: UnsafeLongBackedBitBuf,
        deltaX: Int,
        deltaZ: Int,
    ) {
        buffer.pBits(2, 1)
        buffer.pBits(3, CellOpcodes.singleCellMovementOpcode(deltaX, deltaZ))
    }

    /**
     * Writes a dual cell movement bitcode.
     * @param buffer the buffer into which to write the bitcode.
     * @param deltaX the x-coordinate delta the player moved.
     * @param deltaZ the z-coordinate delta the player moved.
     * @throws ArrayIndexOutOfBoundsException if the provided deltas do not result in a
     * dual-cell movement.
     */
    @Throws(ArrayIndexOutOfBoundsException::class)
    private fun pRun(
        buffer: UnsafeLongBackedBitBuf,
        deltaX: Int,
        deltaZ: Int,
    ) {
        buffer.pBits(2, 2)
        buffer.pBits(4, CellOpcodes.dualCellMovementOpcode(deltaX, deltaZ))
    }

    /**
     * Writes a low-distance movement block, capped to a maximum delta of 15 coordinates
     * as well as any level changes.
     * @param buffer the buffer into which to write the bitcode.
     * @param deltaX the x-coordinate delta the player moved.
     * @param deltaZ the z-coordinate delta the player moved.
     * @param deltaLevel the level-coordinate delta the player moved.
     */
    private fun pSmallTeleport(
        buffer: UnsafeLongBackedBitBuf,
        deltaX: Int,
        deltaZ: Int,
        deltaLevel: Int,
    ) {
        buffer.pBits(2, 3)
        buffer.pBits(1, 0)
        buffer.pBits(2, deltaLevel and 0x3)
        buffer.pBits(5, deltaX and 0x1F)
        buffer.pBits(5, deltaZ and 0x1F)
    }

    /**
     * Writes a long-distance movement block, completely uncapped for the game world.
     * @param buffer the buffer into which to write the bitcode.
     * @param deltaX the x-coordinate delta the player moved.
     * @param deltaZ the z-coordinate delta the player moved.
     * @param deltaLevel the level-coordinate delta the player moved.
     */
    private fun pLargeTeleport(
        buffer: UnsafeLongBackedBitBuf,
        deltaX: Int,
        deltaZ: Int,
        deltaLevel: Int,
    ) {
        buffer.pBits(2, 3)
        buffer.pBits(1, 1)
        buffer.pBits(2, deltaLevel and 0x3)
        buffer.pBits(14, deltaX and 0x3FFF)
        buffer.pBits(14, deltaZ and 0x3FFF)
    }

    public companion object {
        /**
         * The default capacity of the backing byte buffer into which all player info is written.
         */
        private const val BUF_CAPACITY: Int = 40_000

        // Player indices only use 11 bits. The sign bit stores the WAS_STATIONARY snapshot
        // alongside each resolution-list entry so both protocol passes avoid a dependent array read.
        private const val INDEX_MASK: Int = 0x7FFF
        private const val STATIONARY_INDEX_SHIFT: Int = 15

        /**
         * The constant id for the root world.
         */
        public const val ROOT_WORLD: Int = 0

        private val logger = InlineLogger()
    }
}
