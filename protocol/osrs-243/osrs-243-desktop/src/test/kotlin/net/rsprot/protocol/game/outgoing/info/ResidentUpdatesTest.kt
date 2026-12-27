package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import io.netty.buffer.UnpooledByteBufAllocator
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.game.outgoing.info.npcinfo.DeferredNpcInfoProtocolSupplier
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatar
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcVisibilityFilter
import net.rsprot.protocol.internal.game.outgoing.info.util.ZoneIndexStorage
import net.rsprot.protocol.update.UpdateBackend
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResidentUpdatesTest {
    @Test
    fun `resident history survives fallback and sparse actor changes`() {
        val expected = capture(false)
        val actual = capture(true)
        for (i in expected.indices) assertEquals(expected[i], actual[i], "Capture $i")
    }

    private fun capture(joint: Boolean): List<String> {
        val allocator = UnpooledByteBufAllocator(true)
        val storage = ZoneIndexStorage(ZoneIndexStorage.NPC_CAPACITY)
        val supplier = DeferredNpcInfoProtocolSupplier()
        val factory = generateNpcAvatarFactory(allocator, storage, supplier)
        val filter = NpcVisibilityFilter()
        val protocol =
            generateInfoProtocolContext(
                allocator,
                storage,
                factory,
                npcFilter = filter,
                protocolSupplier = supplier,
            ).protocols
        val resident = protocol.javaClass.getField("residentTicks")
        val accelerated = joint && UpdateBackend.selected != UpdateBackend.CPU

        fun login(index: Int) =
            protocol.alloc(index, OldSchoolClientType.DESKTOP).apply {
                updateRootCoord(0, 3200, 3200)
                updateRootBuildAreaCenteredOnPlayer(3200, 3200)
                val login = Unpooled.buffer(5000)
                playerInfo.handleAbsolutePlayerPositions(login)
                login.release()
            }
        val players = Array(64) { login(if (it == 63) 2047 else it * 3 + 1) }
        val types = intArrayOf(4095, 4096, 16384, 131072, 16777215)
        val clocks = intArrayOf(0, 262143, 262144, 524288, -1)
        val npcs =
            Array(types.size) {
                factory.alloc(65534 - it * 512, types[it], 0, 3219, 3200, clocks[it], it, size = 3)
            }
        val restricted = factory.alloc(777, 123, 0, 3200, 3200, specific = true)
        players.first().npcInfo.setSpecific(restricted)
        val crowded = ArrayList<NpcAvatar>()
        val captures = ArrayList<String>()
        val pinned = ArrayList<Pair<ByteBuf, String>>()
        try {
            repeat(26) { tick ->
                val previous = resident.getLong(protocol)
                val subject = players[2].playerInfo.avatar
                when (tick) {
                    2 -> {
                        for (npc in npcs.reversed()) npc.teleport(0, 3183, 3200, false)
                        subject.extendedInfo.apply {
                            setColour(1, 3)
                            setFacePlayer(1, true, 0, 0)
                            setNameExtras("[", "]", "!")
                            setWornObj(3, 4151, -1, -1)
                            setMoveSpeed(2)
                            setTempMoveSpeed(-1)
                            setSay("Hello there")
                            setSequence(808, 3)
                            addHitMark(7, 1, 2, 3, 42)
                        }
                    }
                    3 -> {
                        npcs[0].crawl(1, 0)
                        npcs[1].walk(1, 0)
                        npcs[1].walk(0, 1)
                        npcs[2].extendedInfo.setSay("Multi word NPC speech")
                        npcs[3].extendedInfo.setFacePlayer(1, true, 0, 0)
                        npcs[3].setInaccessible(true)
                        subject.hidden = true
                    }
                    4 -> {
                        players.last().npcInfo.setSpecific(restricted)
                        filter.setHidden(1, 777, true)
                        filter.setHidden(2047, 65534, true)
                        filter.setHidden(2047, 64510, true)
                        subject.hidden = false
                        npcs[3].setInaccessible(false)
                    }
                    5 -> {
                        subject.extendedInfo.apply {
                            setSpotAnim(0, 123, 0, 20)
                            setTinting(0, 1, 2, 3, 4, 5)
                            setTransparency(0, 5, 0, 1, true)
                            setFreeze(0, 5, false)
                            addHeadBar(1, 2, 3, 15)
                            setExactMove(1, 0, 1, 2, 0, 2, 0)
                            setSequence(808, 2)
                            setColour(1, 4)
                        }
                        npcs[2].extendedInfo.apply {
                            setNameChange("Guard")
                            setSpotAnim(0, 123, 0, 20)
                            addHeadBar(1, 2, 3, 15)
                            setTinting(0, 1, 2, 3, 4, 5)
                            setCombatLevelChange(53)
                            setVisibleOps(3)
                            setHeadIconChange(0, 2, 3)
                        }
                    }
                    6 -> {
                        filter.clearPlayer(1)
                        filter.clearNpc(65534)
                        players.last().npcInfo.clearSpecific(restricted)
                        npcs[2].extendedInfo.resetHeadIcons()
                        players[0].updateRootCoord(0, 3207, 3200)
                        subject.extendedInfo.setMoveSpeed(0)
                    }
                    7 -> {
                        factory.release(npcs[0])
                        npcs[0] = factory.alloc(65534, 5000, 0, 3201, 3200)
                        protocol.dealloc(players[1])
                        players[1] = login(4)
                    }
                    9 -> {
                        subject.extendedInfo.setSay("Another message")
                        subject.extendedInfo.setFaceAngle(512)
                        npcs[1].extendedInfo.setFacePlayer(1, true, 0, 0)
                    }
                    10 -> {
                        filter.clearNpc(64510)
                        subject.extendedInfo.setSequence(22, 1)
                    }
                    12 -> {
                        players[3].playerInfo.avatar.hidden = true
                        for ((buffer, original) in pinned) {
                            assertEquals(original, ByteBufUtil.hexDump(buffer))
                            buffer.release()
                        }
                        pinned.clear()
                    }
                    13 -> {
                        subject.extendedInfo.setSay("non-ASCII £")
                        players[3].playerInfo.avatar.apply {
                            hidden = false
                            extendedInfo.setSay("£")
                        }
                    }
                    14 -> {
                        players[0].updateRootCoord(0, 3200, 3200)
                        filter.setHidden(2047, 777, true)
                    }
                    15 -> {
                        filter.setHidden(2047, 777, false)
                        npcs[2].teleport(0, 3204, 3204, true)
                        npcs[1].teleport(0, 3204, 3204, true)
                        npcs[1].extendedInfo.setSay("Back")
                    }
                    // Overfill a device zone. No partially computed row can be
                    // published, and dropping back below the cap must recover.
                    17 -> repeat(257) { crowded.add(factory.alloc(it, 123, 0, 3208, 3208)) }
                    18 -> subject.extendedInfo.setColour(2, 4)
                    19 -> crowded.last().teleport(0, 3264, 3264, true)
                    20 -> crowded.first().walk(1, 0)
                    22 ->
                        subject.extendedInfo.apply {
                            for (slot in 0..4) setColour(slot, slot + 20)
                        }
                    23 ->
                        subject.extendedInfo.apply {
                            setColour(2, 31)
                            setWornObj(2, 4151, -1, -1)
                            setNameExtras("[Prefix]", "_", "!")
                        }
                    24 ->
                        subject.extendedInfo.apply {
                            setForceModelRefresh(true)
                            setColour(3, 32)
                        }
                    25 -> subject.extendedInfo.setColour(4, 33)
                }
                if (joint) {
                    protocol.update()
                } else {
                    protocol.worldEntityInfoProtocol.update()
                    protocol.playerInfoProtocol.update()
                    protocol.npcInfoProtocol.update()
                }
                if (accelerated && tick >= 2 && tick !in listOf(7, 11, 17, 18)) {
                    assertEquals(previous + 1, resident.getLong(protocol), "Resident tick $tick")
                }
                if (accelerated && tick in listOf(7, 11, 17, 18)) assertEquals(previous, resident.getLong(protocol))
                for ((index, viewer) in players.withIndex()) {
                    val packets = viewer.getPackets().rootWorldInfoPackets
                    val player = checkNotNull(packets.playerInfo.getOrNull())
                    val npc = checkNotNull(packets.npcInfo.getOrNull())
                    val world = checkNotNull(packets.worldEntityInfo.getOrNull())
                    for (packet in listOf(player, npc, world)) {
                        val bytes = packet.content()
                        val hex = ByteBufUtil.hexDump(bytes)
                        captures.add(hex)
                        if (accelerated && index == 0 && (tick == 9 || tick == 10) && packet !== world) {
                            assertTrue(bytes.isReadOnly)
                            pinned.add(bytes.retainedDuplicate() to hex)
                        }
                    }
                    captures.add(viewer.playerInfo.getHighResolutionIndices().toString())
                    captures.add(viewer.npcInfo.getHighResolutionIndices(0).toString())
                    player.consume()
                    player.release()
                    npc.consume()
                    npc.release()
                    world.consume()
                    world.release()
                }
                for (npc in npcs + restricted) {
                    captures.add(npc.getObserverCount().toString())
                    captures.add(npc.getObservingPlayerIndices().sorted().toString())
                }
            }
        } finally {
            factory.release(restricted)
            for ((buffer, _) in pinned) buffer.release()
            players.forEach(protocol::dealloc)
            npcs.forEach(factory::release)
            crowded.forEach(factory::release)
            drainInfoPacketRecycler(protocol::update)
            allocator.assertAllBuffersReleased()
        }
        return captures
    }
}
