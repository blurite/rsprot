import io.netty.buffer.ByteBuf
import io.netty.buffer.PooledByteBufAllocator
import io.netty.buffer.Unpooled
import net.rsprot.compression.HuffmanCodec
import net.rsprot.compression.provider.DefaultHuffmanCodecProvider
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.game.outgoing.codec.npcinfo.DesktopLowResolutionChangeEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.writer.NpcAvatarExtendedInfoDesktopWriter
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.writer.PlayerAvatarExtendedInfoDesktopWriter
import net.rsprot.protocol.game.outgoing.codec.worldentity.DesktopWorldEntityResolutionChangeEncoder
import net.rsprot.protocol.game.outgoing.codec.worldentity.extendedinfo.WorldEntityAvatarExtendedInfoDesktopWriter
import net.rsprot.protocol.game.outgoing.info.InfoProtocols
import net.rsprot.protocol.game.outgoing.info.filter.DefaultExtendedInfoFilter
import net.rsprot.protocol.game.outgoing.info.npcinfo.DeferredNpcInfoProtocolSupplier
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatarFactory
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatarFilter
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcInfo
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcInfoProtocol
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerAvatarFactory
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerInfoProtocol
import net.rsprot.protocol.game.outgoing.info.worker.DefaultProtocolWorker
import net.rsprot.protocol.game.outgoing.info.worker.ProtocolWorker
import net.rsprot.protocol.game.outgoing.info.worker.SingleThreadProtocolWorker
import net.rsprot.protocol.game.outgoing.info.worldentityinfo.WorldEntityAvatar
import net.rsprot.protocol.game.outgoing.info.worldentityinfo.WorldEntityAvatarFactory
import net.rsprot.protocol.game.outgoing.info.worldentityinfo.WorldEntityProtocol
import net.rsprot.protocol.internal.client.ClientTypeMap
import net.rsprot.protocol.internal.game.outgoing.info.util.ZoneIndexStorage
import java.io.DataOutputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors

// Use a complete eight-bit Huffman table so the fixture also exercises public chat.
private class World(val size: Int, scenario: String, worker: ProtocolWorker) {
    private val standard = java.lang.Boolean.getBoolean("net.rsprot.standardReplay")
    private val smoke = java.lang.Boolean.getBoolean("net.rsprot.smokeReplay")
    private val zones = scenario == "zones"
    private val transition = scenario == "transition" || zones
    private val dynamic = scenario == "dynamic"
    private val visibility = scenario == "visibility"

    // The same driver also compiles on stock, where the optional filter does not exist.
    private val snapshot =
        if (visibility && !standard) {
            try {
                Class.forName("net.rsprot.protocol.game.outgoing.info.npcinfo.NpcVisibilityFilter")
                    .getConstructor().newInstance() as NpcAvatarFilter
            } catch (_: ClassNotFoundException) {
                null
            }
        } else {
            null
        }
    private val setHidden =
        snapshot?.javaClass?.getMethod("setHidden", Integer.TYPE, Integer.TYPE, java.lang.Boolean.TYPE)
    private var phase = 0
    private val worldFactory: WorldEntityAvatarFactory
    private val worlds = arrayOfNulls<WorldEntityAvatar>(2)
    private val churn = scenario == "churn"
    private val resize = scenario == "resize"

    // In the stress case every actor moves and sends overhead text.
    // Cover all 80 NPC rooms while keeping seven full player crowds.
    private val full = scenario == "full"
    private val packed = scenario == "packed" || full
    private val crowded = resize || packed
    private val npcWidth = if (crowded) 125 else size * 5
    val protocols: InfoProtocols
    val factory: NpcAvatarFactory

    init {
        val alloc = PooledByteBufAllocator.DEFAULT
        val huffman = DefaultHuffmanCodecProvider(HuffmanCodec.create(Unpooled.wrappedBuffer(ByteArray(256) { 8 })))
        val storage = ZoneIndexStorage(ZoneIndexStorage.NPC_CAPACITY)
        val supplier = DeferredNpcInfoProtocolSupplier()
        factory =
            NpcAvatarFactory(
                alloc, DefaultExtendedInfoFilter(), listOf(NpcAvatarExtendedInfoDesktopWriter()),
                huffman, storage, supplier,
            )
        val npcCodec =
            ClientTypeMap.of(listOf(DesktopLowResolutionChangeEncoder()), OldSchoolClientType.COUNT) {
                it.clientType
            }
        val filter =
            when {
                dynamic -> NpcAvatarFilter { player, index -> (index + player + phase) % 7 != 0 }
                visibility -> snapshot ?: NpcAvatarFilter { player, index -> !excluded(player, index) }
                else -> null
            }
        val npc = NpcInfoProtocol(alloc, npcCodec, factory, { _, e -> throw e }, worker, storage, filter)
        supplier.supply(npc)
        val zones = ZoneIndexStorage(ZoneIndexStorage.WORLDENTITY_CAPACITY)
        worldFactory =
            WorldEntityAvatarFactory(alloc, zones, listOf(WorldEntityAvatarExtendedInfoDesktopWriter()), huffman)
        val worldProtocol =
            WorldEntityProtocol(
                alloc,
                exceptionHandler = { _, e -> throw e },
                factory = worldFactory,
                worker = worker,
                resolutionChangeEncoders =
                    ClientTypeMap.of(
                        listOf(DesktopWorldEntityResolutionChangeEncoder()),
                        OldSchoolClientType.COUNT,
                    ) { it.clientType },
                zoneIndexStorage = zones,
            )
        val player =
            PlayerInfoProtocol(
                alloc,
                worker,
                PlayerAvatarFactory(
                    alloc,
                    DefaultExtendedInfoFilter(),
                    listOf(PlayerAvatarExtendedInfoDesktopWriter()),
                    huffman,
                ),
            )
        protocols = InfoProtocols(player, npc, worldProtocol)
    }

    private fun x(
        i: Int,
        width: Int,
    ) = 3200 + i / width * 32 + i % 6

    private fun z(i: Int) = 3200 + i % 8

    // Room centres stay 32 tiles apart. A 14x14 grid fits in the default
    // view even when walking or running, then forces automatic range changes.
    // Spread the final 208 viewers round-robin over the remaining 73 rooms.
    private fun room(i: Int) = if (full && i >= 7 * size) 7 + (i - 7 * size) % 73 else i / size

    private fun playerX(i: Int) = 3200 + room(i) * 32 + if (resize) i % size % 14 else i % 6

    private fun playerZ(i: Int) = if (resize) 3200 + i % size / 14 % 14 else z(i)

    // Retain a full crowded room, a complete resize group and paired churn rooms.
    private val playerCount =
        when {
            !smoke -> 2000
            crowded -> size
            churn -> size * 4
            else -> 64
        }
    private val npcCount = if (smoke) (playerCount / size) * npcWidth else 10000
    private val viewers = Array(playerCount) { i -> login(i) }

    private fun login(i: Int) =
        protocols.alloc(i + 1, OldSchoolClientType.DESKTOP).apply {
            updateRootCoord(0, playerX(i), playerZ(i))
            updateRootBuildAreaCenteredOnPlayer(playerX(i), playerZ(i))
            if (packed) playerInfo.avatar.setPreferredPlayerCountLimit(size + 1)
            if (resize && i % 41 == 0) playerInfo.avatar.setHighPriority()
            val login = Unpooled.buffer(5000)
            playerInfo.handleAbsolutePlayerPositions(login)
            login.release()
        }

    private val npcs =
        Array(npcCount) { i -> factory.alloc(i, 100, 0, x(i, npcWidth), z(i), specific = visibility && i == 7) }

    // Add one NPC per remote zone. Replace a quarter of the zones per tick
    // so an eight-tick replay visits more keys than the device table holds.
    private val remote =
        Array(if (zones) 15964 else 0) { i ->
            factory.alloc(10000 + i, 100, 0, (i % 512) * 8, 6400 + (i / 512) * 8)
        }

    private fun excluded(
        player: Int,
        npc: Int,
    ): Boolean = phase > 0 && player <= 16 && npc in 1..7 && (player + npc + phase) % 3 == 0

    private fun changeVisibility(t: Int) {
        phase = t + 1
        for (i in 0 until 16) {
            for (id in 1..7) setHidden?.invoke(snapshot, i + 1, id, excluded(i + 1, id))
            if ((i + t) % 2 == 0) viewers[i].npcInfo.setSpecific(npcs[7]) else viewers[i].npcInfo.clearSpecific(npcs[7])
        }
        for (i in viewers.indices step 16) {
            with(viewers[i].playerInfo.avatar.extendedInfo) {
                setSpotAnim(0, 100 + t, 0, 20)
                setTinting(0, 1, 2, 3, 4, 5)
                setChat(0, 0, 0, false, "room $i $t", null)
                setTransparency(0, 5, 0, t, true)
                setFreeze(0, 5, false)
                addHeadBar(1, 2, 3, 15)
                setExactMove(1, 0, 1, 2, 0, 2, 0)
                setColour(1, t)
            }
        }
        for (i in 1 until npcs.size step npcWidth) {
            with(npcs[i].extendedInfo) {
                if (t == 0) {
                    setNameChange("Guard")
                    setCombatLevelChange(53)
                    setHeadIconChange(0, 2, 3)
                    setVisibleOps(3)
                    setHeadCustomisation(listOf(1, 2), listOf(3), listOf(4))
                    setBodyCustomisation(listOf(1, 2), listOf(3), listOf(4))
                }
                if (t == 4) resetHeadIcons()
                setSpotAnim(0, 123, 0, 20)
                setExactMove(1, 0, 1, 2, 0, 2, 0)
                addHeadBar(1, 2, 3, 15)
            }
        }
    }

    init {
        if (resize) {
            for ((i, viewer) in viewers.withIndex()) {
                val target = i / size * size + (i % size + 97) % size
                viewer.playerInfo.setHighPriority(viewers[target].playerInfo.avatar)
            }
        }
    }

    private fun record(
        dump: DataOutputStream?,
        buf: ByteBuf,
    ): Int {
        val n = buf.readableBytes()
        if (dump != null) {
            dump.writeShort(n)
            buf.getBytes(buf.readerIndex(), dump, n)
        }
        return n
    }

    private fun movePlayers(t: Int) {
        for (i in viewers.indices) {
            val dx = if (t >= 0 && (full || i % 2 == 0) && t % 2 == 0) 1 else 0
            if (crowded && t >= 0) {
                val avatar = viewers[i].playerInfo.avatar
                // A rotating sixteenth changes rooms in the adaptive case.
                val shift = if (resize && i % 16 == t) 32 else 0
                val dest = playerX(i) + shift + if (dx != 0 && i % 4 == 0) 2 else dx
                viewers[i].updateRootCoord(0, dest, playerZ(i))
                if (resize) viewers[i].updateRootBuildAreaCenteredOnPlayer(dest, playerZ(i))
                val blocks = avatar.extendedInfo
                if (i % 4 == t % 4) blocks.setColour(0, t + 1)
                if (i % 2 == t % 2) blocks.setSequence(808 + t, 0)
                if (i % 8 == (t + 1) % 8) {
                    val target = i / size * size + (i % size + 1) % minOf(size, viewers.size - i / size * size)
                    blocks.addHitMark(target + 1, 1, 2, 3, 5 + t)
                }
            } else if (churn && t >= 0) {
                val avatar = viewers[i].playerInfo.avatar
                val away = i % 8 == t
                val tile = x(i, size) + dx + if (away) 32 else 0
                // Some transitions also change the coarse region and/or plane.
                val dest = if (away && i % 32 < 8) tile + 8192 else tile
                val level = if (i % 32 == t + 8) 1 else 0
                viewers[i].updateRootCoord(level, dest, z(i))
                viewers[i].updateRootBuildAreaCenteredOnPlayer(dest, z(i))
                avatar.hidden = i % 64 == t + 16
                val blocks = avatar.extendedInfo
                if (i % 2 == t % 2) blocks.setColour(0, t + 1)
                if (i % 4 == t % 4) {
                    blocks.setSequence(808 + t, 0)
                    blocks.addHitMark((i + 1) % viewers.size + 1, 1, 2, 3, 5 + t)
                }
            } else {
                viewers[i].updateRootCoord(0, (if (full) playerX(i) else x(i, size)) + dx, z(i))
            }
            if (t >= 0 && (full || i % 8 == t % 8)) viewers[i].playerInfo.avatar.extendedInfo.setSay("hi")
        }
    }

    private fun moveNpcs(t: Int) {
        if (t >= 0) {
            if (churn) {
                val width = size * 5
                for ((i, npc) in npcs.withIndex()) {
                    val mobile = i / width % 2 == 0 && i % width < 64
                    if (mobile) {
                        // 32 of 125 NPCs change zones in each direction per pair.
                        val shift = if (i % 2 == t % 2) 32 else 0
                        npc.teleport(0, x(i, width) + shift, z(i), true)
                    } else if (i % 2 == 0) {
                        npc.walk(if (t % 2 == 0) 1 else -1, 0)
                    }
                    if (i % 4 == t % 4) {
                        npc.extendedInfo.setSequence(808 + t, 0)
                        npc.extendedInfo.addHitMark(i % viewers.size + 1, 1, 2, 3 + t)
                    }
                }
            } else {
                for (i in npcs.indices step (if (full) 1 else 2)) npcs[i].walk(if (t % 2 == 0) 1 else -1, 0)
            }
            val speakers = if (full) npcs.indices else (t % 8 until npcs.size step 8)
            for (i in speakers) npcs[i].extendedInfo.setSay("hi")
        }
    }

    private fun changeWorld(t: Int) {
        phase = t
        if (t == 0) {
            protocols.dealloc(viewers[10])
            viewers[10] = login(10)
            for (w in worlds.indices) {
                worlds[w] =
                    worldFactory.alloc(
                        w + 1, w + 1, 0, 1, 1, 1600 + w, 1600, 0, 1,
                        (3202 + w) * 128 + 64, 3202 * 128 + 64, 0, 0, 0,
                    )
            }
        }
        if (t == 6) {
            for (w in worlds.indices) {
                worldFactory.release(checkNotNull(worlds[w]))
                worlds[w] = null
            }
        }
        if (t == 4) {
            val viewer = viewers[4]
            viewer.playerInfo.onReconnect()
            viewer.npcInfo.onReconnect()
            viewer.worldEntityInfo.onReconnect()
            val login = Unpooled.buffer(5000)
            viewer.playerInfo.handleAbsolutePlayerPositions(login)
            login.release()
        }
        for (w in worlds.indices) {
            val index = 1 + w
            if (worlds[w] != null) viewers[index].updateRootCoord(0, 12801 + 8 * w, 12801)
            factory.release(npcs[index])
            val tile = if (worlds[w] != null) 12801 else 3201
            npcs[index] = factory.alloc(index, 70000 + t, 0, tile + 8 * w, tile, spawnCycle = 1 shl (16 + t), size = 3)
        }
        factory.release(npcs[7])
        npcs[7] = factory.alloc(7, 4100 + t, 0, 3202, 3203, specific = true)
        viewers[t].npcInfo.setSpecific(npcs[7])
        for (i in viewers.indices step 23) {
            with(viewers[i].playerInfo.avatar.extendedInfo) {
                setName("Viewer$i")
                setNameExtras("[", "]", "!")
                setCombatLevel(120 + t)
                setWornObj(3, 4151 + t, -1, -1)
                setIdentKit(0, t)
                setColour(1, t)
                setMoveSpeed(1)
                setTempMoveSpeed(2)
                setChat(0, 0, 0, false, "update $i $t", null)
                setSequence(808 + t, 2)
                setSpotAnim(0, 100 + t, 0, 20)
                addHitMark(1, 1, 2, 3, 5 + t)
                addHeadBar(1, 2, 3, 15)
                setFacePlayer(1, true, 0, 0)
                setExactMove(1, 0, 1, 2, 0, 2, 0)
                setTinting(0, 1, 2, 3, 4, 5)
                setTransparency(0, 5, 0, t, true)
                setFreeze(0, 5, false)
            }
        }
        for (i in npcs.indices step 37) {
            with(npcs[i].extendedInfo) {
                setNameChange("Npc$t")
                setCombatLevelChange(53)
                setSequence(808, 0)
                setSpotAnim(0, 123, 0, 20)
                setFacePlayer(1, true, 0, 0)
                addHitMark(1, 1, 2, 3 + t)
                addHeadBar(1, 2, 3, 15)
                setExactMove(1, 0, 1, 2, 0, 2, 0)
                setTinting(0, 1, 2, 3, 4, 5)
                setTransparency(0, 5, 0, t, true)
                setFreeze(0, 5, false)
                setVisibleOps(3)
                setHeadIconChange(0, 2, 3)
                setHeadCustomisation(listOf(1, 2), listOf(3), listOf(4))
                setBodyCustomisation(listOf(1, 2), listOf(3), listOf(4))
            }
        }
    }

    fun tick(
        t: Int,
        dump: DataOutputStream?,
    ): Long {
        movePlayers(t)
        moveNpcs(t)
        if (dynamic && t >= 0) changeWorld(t)
        if (visibility && t >= 0) changeVisibility(t)
        if (transition && t >= 0) {
            for (i in t % 4 until remote.size step 4) {
                val z = 6656 + (t / 4) * 256 + (i / 512) * 8
                remote[i].teleport(0, (i % 512) * 8, z, true)
            }
            viewers[0].playerInfo.avatar.hidden = t == 4
            if (t == 1) viewers[1].playerInfo.avatar.extendedInfo.setColour(1, 3)
            if (t == 2) viewers[2].playerInfo.avatar.extendedInfo.setTinting(0, 1, 2, 3, 4, 5)
            // The odd index is stationary. Cover absent ticks, cross-zone replacement,
            // same-zone re-entry and a replacement with unchanged list position.
            when (t) {
                0 -> factory.release(npcs[7])
                2 -> npcs[7] = factory.alloc(7, 4102, 0, 3202, 3203)
                3, 4, 5 -> {
                    factory.release(npcs[7])
                    npcs[7] = factory.alloc(7, 4100 + t, 0, if (t == 5) 3211 else 3202, 3203)
                }
                6 -> {
                    npcs[7].teleport(0, 3220, 3203, true)
                    npcs[7].teleport(0, 3211, 3203, true)
                }
                7 -> npcs[7].extendedInfo.setSequence(808, 0)
            }
        }
        if (standard) {
            // Bypass joint assembly, shared packets and resident selection.
            protocols.worldEntityInfoProtocol.update()
            protocols.playerInfoProtocol.update()
            protocols.npcInfoProtocol.update()
        } else {
            protocols.update()
        }
        var bytes = 0L
        for (viewer in viewers) {
            val packets = viewer.getPackets()
            val root = packets.rootWorldInfoPackets
            val entity = checkNotNull(root.worldEntityInfo.getOrNull())
            val player = checkNotNull(root.playerInfo.getOrNull())
            val npc = checkNotNull(root.npcInfo.getOrNull())
            bytes += record(dump, entity.content())
            bytes += record(dump, player.content())
            bytes += record(dump, npc.content())
            if (dump != null) {
                dump.writeBoolean(npc.empty)
                dump.writeInt(viewer.playerInfo.avatar.getResizeRange())
                dump.writeIndices(viewer.playerInfo.getHighResolutionIndices())
                dump.writeIndices(viewer.npcInfo.getHighResolutionIndices(NpcInfo.ROOT_WORLD))
                dump.writeIndices(packets.removedWorldIndices)
                dump.writeInt(packets.activeWorlds.size)
            }
            entity.consume()
            entity.release()
            player.consume()
            player.release()
            npc.consume()
            npc.release()
            for (world in packets.activeWorlds) {
                val local = checkNotNull(world.npcInfo.getOrNull())
                dump?.writeInt(world.worldId)
                dump?.writeIndices(viewer.npcInfo.getHighResolutionIndices(world.worldId))
                bytes += record(dump, local.content())
                local.consume()
                local.release()
            }
        }
        return bytes
    }

    private fun DataOutputStream.writeIndices(indices: List<Int>) {
        writeInt(indices.size)
        for (index in indices) writeShort(index)
    }
}

public fun main(args: Array<String>) {
    val (scenario, workers, warm, samples) = args
    val pool = if (workers == "1") null else Executors.newFixedThreadPool(workers.toInt())
    try {
        val worker = if (pool == null) SingleThreadProtocolWorker() else DefaultProtocolWorker(0, pool)
        val size =
            when (scenario) {
                "full", "packed" -> 256
                "churn" -> 25
                "resize" -> 400
                "dynamic", "mixed", "transition", "visibility", "zones" -> 16
                else -> error("Unknown workload $scenario")
            }
        val world = World(size, scenario, worker)
        val backend =
            try {
                Class.forName("net.rsprot.protocol.update.UpdateBackend").getField("implementation").get(null)
            } catch (_: ClassNotFoundException) {
                "stock"
            }
        System.err.println("Running $scenario / $workers workers / $backend")

        fun replay() {
            val digest = MessageDigest.getInstance("SHA-256")
            DataOutputStream(DigestOutputStream(OutputStream.nullOutputStream(), digest)).use { out ->
                repeat(8) { world.tick(it, out) }
            }
            println("digest," + digest.digest().joinToString("") { "%02x".format(it) })
        }
        if (java.lang.Boolean.getBoolean("net.rsprot.standardReplay")) {
            check(backend == "Kotlin" && workers == "1")
        }
        if (java.lang.Boolean.getBoolean("net.rsprot.smokeReplay")) {
            world.tick(-1, null)
        } else {
            repeat(5) { world.tick(-1, null) }
            replay()
            repeat(warm.toInt()) { world.tick(it % 8, null) }
        }
        fun counters() {
            for (field in listOf(
                "residentTicks",
                "residentPlayerOnlyTicks",
                "assembledTicks",
                "assembledObservers",
                "uploadedBytes",
            )) {
                runCatching { world.protocols.javaClass.getField(field) }.getOrNull()?.let {
                    println(field + "," + it.getLong(world.protocols))
                }
            }
        }

        // Optional exhaustive replay is deliberately outside the timing path.
        if (java.lang.Boolean.getBoolean("net.rsprot.verifyEveryTick")) {
            counters()
            val digest = MessageDigest.getInstance("SHA-256")
            DataOutputStream(DigestOutputStream(OutputStream.nullOutputStream(), digest)).use { out ->
                repeat(samples.toInt()) { tick ->
                    world.tick(tick % 8, out)
                    val hash = digest.digest().joinToString("") { "%02x".format(it) }
                    println("capture,$tick,$hash")
                }
            }
            counters()
            return
        }
        val times = LongArray(samples.toInt())
        val bytes = LongArray(times.size)

        counters()
        for (i in times.indices) {
            val start = System.nanoTime()
            bytes[i] = world.tick(i % 8, null)
            times[i] = System.nanoTime() - start
        }
        counters()
        replay()
        for (i in times.indices) println("tick,$i," + times[i] + "," + bytes[i])
    } finally {
        pool?.shutdown()
    }
}
