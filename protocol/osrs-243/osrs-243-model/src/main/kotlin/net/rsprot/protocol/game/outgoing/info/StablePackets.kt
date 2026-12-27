@file:OptIn(ExperimentalUnsignedTypes::class)

package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatarRepository
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcInfoProtocol
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerInfoProtocol
import net.rsprot.protocol.internal.RSProtFlags
import net.rsprot.protocol.internal.game.outgoing.info.CoordGrid
import net.rsprot.protocol.update.UpdateBackend
import net.rsprot.protocol.update.UpdateBatch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Arrays
import java.util.concurrent.Callable

/**
 * Fast path for unchanged local lists. Both protocols still own their state. Before using
 * a list, prove that its members are exactly the occupants visible in the current tick.
 * A failed proof leaves the regular transitions and extended-info writers in charge.
 */
internal class StablePackets {
    // The body is populated only after a complete match. Avoid reserving a direct
    // arena on servers using custom filters, instances or adaptive view distances.
    private val input by lazy { ByteBuffer.allocateDirect(16 * 1024 * 1024).order(ByteOrder.nativeOrder()) }
    private val lists by lazy { input.asShortBuffer() }
    private val template by lazy { Unpooled.wrappedBuffer(input.duplicate()) }
    private val playerRows = IntArray(2048)
    private val npcRows = IntArray(2048)
    private val cpu = arrayOfNulls<CpuRow>(4096)
    private val jobs = ArrayList<Callable<Unit>>()
    private val players = IntArray(2048)
    private val npcs = IntArray(NpcAvatarRepository.AVATAR_CAPACITY)
    private val grid = arrayOfNulls<Cell>(4 * 512 * 512)
    private val touched = IntArray(players.size + npcs.size)
    private var cellCount = 0
    private var rows = 0
    private var cursor = 0

    internal val selected = BooleanArray(2048)
    internal var selectedCount = 0
        private set
    internal var uploadBytes = 0L
        private set
    internal val quiet = LongArray(32)
    internal val appearances = IntArray(2048)

    private class Cell {
        var minX = Int.MAX_VALUE
        var maxX = 0
        var minZ = Int.MAX_VALUE
        var maxZ = 0
        var eligible = true
        var playerCount = 0
        var npcCount = 0
        var playerRow = -1
        var npcRow = -1
        var playerOrder: ShortArray? = null
        var npcOrder: ShortArray? = null

        fun include(coord: CoordGrid) {
            minX = minOf(minX, coord.x)
            maxX = maxOf(maxX, coord.x)
            minZ = minOf(minZ, coord.z)
            maxZ = maxOf(maxZ, coord.z)
        }

        fun outside(coord: CoordGrid): Boolean =
            minX > coord.x + 15 || maxX < coord.x - 15 || minZ > coord.z + 15 || maxZ < coord.z - 15
    }

    private fun key(
        level: Int,
        x: Int,
        z: Int,
    ): Int = (level shl 18) or (x shl 9) or z

    private fun add(
        index: Int,
        coord: CoordGrid,
        table: IntArray,
    ): Cell {
        val key = key(coord.level, coord.x ushr 5, coord.z ushr 5)
        val cell =
            grid[key] ?: Cell().also {
                grid[key] = it
                touched[cellCount++] = key
            }
        cell.include(coord)
        if (table === players) cell.playerCount++ else cell.npcCount++
        table[index] = key
        return cell
    }

    private fun isolated(coord: CoordGrid): Boolean {
        val x = coord.x ushr 5
        val z = coord.z ushr 5
        for (i in maxOf(0, x - 1)..minOf(511, x + 1)) {
            for (j in maxOf(0, z - 1)..minOf(511, z + 1)) {
                if (i == x && j == z) continue
                val other = grid[key(coord.level, i, j)] ?: continue
                if (!other.outside(coord)) return false
            }
        }
        return true
    }

    fun matches(
        playerProtocol: PlayerInfoProtocol,
        npcProtocol: NpcInfoProtocol,
    ): Boolean {
        if (RSProtFlags.captureChat || RSProtFlags.captureSay || RSProtFlags.npcInfoPreferClosestNpcs) return false
        for (i in 0 until cellCount) grid[touched[i]] = null
        cellCount = 0
        players.fill(-1)
        npcs.fill(-1)
        for (i in 1 until players.size) {
            if (playerProtocol.coarseChanged(i)) return false
            val info = playerProtocol.getPlayerInfo(i)
            if (info == null) {
                if (npcProtocol.getOrNull(i) != null) return false
                continue
            }
            val avatar = info.avatar
            if (avatar.currentCoord == CoordGrid.INVALID) return false
            val cell = add(i, avatar.currentCoord, players)
            if (avatar.hidden || avatar.allocateCycle == PlayerInfoProtocol.cycleCount ||
                !avatar.extendedInfo.supportsTemplate()
            ) {
                cell.eligible = false
            }
        }
        if (cellCount == 0) return false
        for (i in npcs.indices) {
            val avatar = npcProtocol.avatarRepository.getOrNull(i) ?: continue
            val d = avatar.details
            if (d.currentCoord == CoordGrid.INVALID) return false
            val cell = add(i, d.currentCoord, npcs)
            // Wide footprints may reach an observer whose own cell is otherwise isolated.
            // Expand the bounds used for neighbour rejection, or use the general search if
            // the NPC could cross more than one cell boundary.
            val extra = maxOf(0, d.renderDistance - 15) + avatar.size - 1
            if (extra !in 0..16) return false
            if (extra != 0) {
                cell.maxX = maxOf(cell.maxX, d.currentCoord.x + extra)
                cell.maxZ = maxOf(cell.maxZ, d.currentCoord.z + extra)
                cell.minX = minOf(cell.minX, d.currentCoord.x - extra)
                cell.minZ = minOf(cell.minZ, d.currentCoord.z - extra)
            }
            if (extra != 0 || d.inaccessible || d.specific || d.isTeleporting() ||
                d.allocateCycle == NpcInfoProtocol.cycleCount || d.priorityBitcode and 1 == 0 ||
                !avatar.isActive() || avatar.highResMovementBuffer == null || !avatar.extendedInfo.supportsTemplate()
            ) {
                cell.eligible = false
            }
        }
        for (index in 1 until players.size) {
            val key = players[index]
            if (key < 0) continue
            val cell = checkNotNull(grid[key])
            if (!cell.eligible) continue
            val player = playerProtocol.getPlayerInfo(index) ?: return false
            val npc = npcProtocol.getOrNull(index) ?: return false
            val coord = player.avatar.currentCoord
            val min = CoordGrid(coord.level, cell.minX, cell.minZ)
            val max = CoordGrid(coord.level, cell.maxX, cell.maxZ)
            // In a root world all tiles in this rectangle must be in both the build
            // area and the 15-tile view. No neighbouring cell may overlap that view.
            if (!isolated(coord) || !player.matchesCell(players, key, cell.playerCount, min, max) ||
                !npc.matchesCell(npcs, key, cell.npcCount, coord)
            ) {
                cell.eligible = false
            }
        }
        selected.fill(false)
        selectedCount = 0
        for (i in 1 until players.size) {
            if (players[i] >= 0 && checkNotNull(grid[players[i]]).eligible) {
                selected[i] = true
                selectedCount++
            }
        }
        return selectedCount > 0
    }

    fun list(
        indices: ShortArray,
        count: Int,
        observer: Int,
        npc: Boolean,
        personal: Boolean = false,
    ) {
        // Equal sets alone do not imply equal packets. Check order and previous
        // stationary bits too. A victim can see a different hitmark from everyone else.
        val cell = checkNotNull(grid[players[observer]])
        val rowMap = if (npc) npcRows else playerRows
        if (!personal) {
            val previous = if (npc) cell.npcOrder else cell.playerOrder
            if (previous != null && Arrays.equals(previous, 0, count, indices, 0, count)) {
                rowMap[observer] = if (npc) cell.npcRow else cell.playerRow
                return
            }
            if (npc) {
                cell.npcRow = rows
                cell.npcOrder = indices
            } else {
                cell.playerRow = rows
                cell.playerOrder = indices
            }
        }
        rowMap[observer] = rows
        val header = 16 + rows++ * 16
        input.putInt(header, cursor / 4)
        input.putInt(header + 4, count)
        input.putInt(header + 8, observer)
        input.putInt(header + 12, if (npc) 1 else 0)
        lists.position(cursor / 2)
        lists.put(indices, 0, count)
        cursor += (count * 2 + 3) and -4
    }

    private fun actor(
        index: Int,
        width: Int,
        code: Int,
        common: Int,
        self: Int,
    ) {
        val offset = 65536 + index * 16
        input.putInt(offset, width)
        input.putInt(offset + 4, code)
        input.putInt(offset + 8, common)
        input.putInt(offset + 12, self)
    }

    /** Reuse the actual client codec. A descriptor stores a word offset and byte length. */
    private inline fun mask(write: (ByteBuf) -> Unit): Int {
        if (cursor + 40000 > input.capacity()) return -1
        template.setIndex(cursor, cursor)
        write(template)
        val size = template.writerIndex() - cursor
        if (size > 1023) return -1
        val descriptor = (cursor / 4) or (size shl 22)
        cursor += (size + 3) and -4
        return descriptor
    }

    fun render(
        playerProtocol: PlayerInfoProtocol,
        npcProtocol: NpcInfoProtocol,
    ): Boolean {
        rows = 0
        cursor = 65536 + 16 * (players.size + npcs.size)
        input.putInt(0, -1)
        quiet.fill(-1L)
        quiet[0] = -2L
        appearances.fill(-1)
        for (i in 1 until players.size) {
            if (!selected[i]) continue
            val info = playerProtocol.getPlayerInfo(i) ?: return false
            val npc = npcProtocol.getOrNull(i) ?: return false
            info.writeList(this)
            npc.writeList(this)
        }
        for (i in 1 until players.size) {
            if (!selected[i]) continue
            val info = playerProtocol.getPlayerInfo(i) ?: return false
            val ext = info.avatar.extendedInfo
            val common = if (ext.flags == 0) 0 else mask { ext.writeTemplate(it, 0) }
            val self = if (ext.hasHits()) mask { ext.writeTemplate(it, i) } else common
            if (common == -1 || self == -1) return false
            appearances[i] = ext.appearanceVersion()
            val width = info.templateWidth()
            if (width != 0) quiet[i ushr 6] = quiet[i ushr 6] and (1L shl i).inv()
            actor(i, width, info.templateCode(), common, self)
        }
        for (i in npcs.indices) {
            if (npcs[i] < 0 || !checkNotNull(grid[npcs[i]]).eligible) continue
            val avatar = npcProtocol.avatarRepository.getOrNull(i) ?: return false
            val movement = avatar.highResMovementBuffer ?: return false
            val ext = avatar.extendedInfo
            val desc = if (ext.flags == 0) 0 else mask { ext.writeTemplate(it) }
            if (desc == -1) return false
            val width = movement.readableBits()
            val code = movement.gBitsLong(movement.readerIndex(), width).toInt()
            actor(2048 + i, width, code, desc, desc)
        }
        if (UpdateBackend.selected == UpdateBackend.GPU) {
            return UpdateBatch.render(input, cursor, rows) { output ->
                uploadBytes += output.uploadBytes
                publish(playerProtocol, npcProtocol, output)
            }
        }
        jobs.clear()
        for (row in 0 until rows) {
            val job = cpu[row] ?: CpuRow(row, playerProtocol).also { cpu[row] = it }
            job.complete = false
            jobs.add(job)
        }
        playerProtocol.worker.execute(jobs)
        for (row in 0 until rows) {
            if (cpu[row]?.complete != true) return false
        }
        publish(playerProtocol, npcProtocol, null)
        return true
    }

    private fun publish(
        playerProtocol: PlayerInfoProtocol,
        npcProtocol: NpcInfoProtocol,
        output: UpdateBatch.MappedPackets?,
    ) {
        for (i in 1 until players.size) {
            if (!selected[i]) continue
            val player = checkNotNull(playerProtocol.getPlayerInfo(i))
            val npc = checkNotNull(npcProtocol.getOrNull(i))
            if (output == null) {
                player.publishStable(this, checkNotNull(cpu[playerRows[i]]).packet())
                npc.publishStable(checkNotNull(cpu[npcRows[i]]).packet())
            } else {
                player.publishMapped(this, output.packet(2 * i, playerRows[i]))
                npc.publishMapped(output.packet(2 * i + 1, npcRows[i]))
            }
        }
    }

    /** One worker job per distinct packet. Both CPU backends use the same fields and mask order as Vulkan. */
    private inner class CpuRow(private val row: Int, private val protocol: PlayerInfoProtocol) : Callable<Unit> {
        private val buffer = Unpooled.buffer(512, 8192)
        private val descriptors = IntArray(256)
        var complete = false

        fun packet(): ByteBuffer = buffer.internalNioBuffer(0, buffer.writerIndex())

        override fun call() {
            val header = 16 + row * 16
            val first = input.getInt(header) * 2
            val count = input.getInt(header + 4)
            val self = input.getInt(header + 8)
            val npc = input.getInt(header + 12) != 0
            val info = checkNotNull(protocol.getPlayerInfo(self))
            var masks = 0
            buffer.clear()
            // Reserve the worst-case movement stream before opening a BitBuf.
            buffer.ensureWritable(16 + 4 * count)
            for (pass in 0..(if (npc) 0 else 1)) {
                protocol.batch.writer(buffer).use { bits ->
                    if (npc) bits.pBits(8, count)
                    var skipped = 0
                    for (i in 0 until count) {
                        val slot = lists.get(first + i).toInt() and 0xFFFF
                        if (!npc && slot ushr 15 != pass) continue
                        val key = if (npc) slot + 2048 else slot and 2047
                        val offset = 65536 + key * 16
                        val width = input.getInt(offset)
                        if (width == 0) {
                            skipped++
                            continue
                        }
                        if (skipped != 0) {
                            info.pStationary(bits, skipped - 1)
                            skipped = 0
                        }
                        bits.pBits(width, input.getInt(offset + 4))
                        val desc = input.getInt(offset + if (self == key) 12 else 8)
                        if (desc != 0) descriptors[masks++] = desc
                    }
                    if (skipped != 0) info.pStationary(bits, skipped - 1)
                    if (npc && masks != 0) bits.pBits(16, 0xFFFF)
                }
            }
            if (!npc) {
                protocol.batch.writer(buffer).use { info.pStationary(it, 2047 - count - 1) }
            }
            for (i in 0 until masks) {
                val desc = descriptors[i]
                val bytes = desc ushr 22
                if (buffer.writerIndex() + bytes > 8192) return
                buffer.writeBytes(template, (desc and 0x3FFFFF) * 4, bytes)
            }
            complete = true
        }
    }
}
