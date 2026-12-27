package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import io.netty.buffer.UnpooledByteBufAllocator
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.update.UpdateBackend
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class StablePacketsTest {
    @Test
    fun `shared rows match individual updates through personal masks and overflow`() {
        val individual = replay(false)
        val combined = replay(true)
        assertEquals(individual, combined)
    }

    private fun replay(combined: Boolean): List<String> {
        val allocator = UnpooledByteBufAllocator(true)
        val protocol = generateInfoProtocols(allocator)
        val players =
            List(128) { index ->
                protocol.alloc(index + 1, OldSchoolClientType.DESKTOP).apply {
                    val x = if (index < 112) 3201 else 3265
                    updateRootCoord(0, x, 3201)
                    updateRootBuildAreaCenteredOnPlayer(x, 3201)
                    val login = Unpooled.buffer(5000)
                    playerInfo.handleAbsolutePlayerPositions(login)
                    login.release()
                }
            }
        val result = ArrayList<String>()
        val counter = protocol.javaClass.getField("assembledObservers")
        try {
            repeat(12) { tick ->
                val previous = counter.getLong(protocol)
                if (tick == 3) players[1].playerInfo.avatar.extendedInfo.addHitMark(7, 1, 2, 3, 5)
                if (tick == 4) players[1].playerInfo.avatar.extendedInfo.setColour(1, 3)
                if (tick == 5) players[120].playerInfo.avatar.extendedInfo.setTinting(0, 1, 2, 3, 4, 5)
                // The first group exceeds the shared 8 KiB output slot.
                if (tick == 6) {
                    for (player in players) player.playerInfo.avatar.extendedInfo.setSay("a".repeat(80))
                }
                players.first().playerInfo.avatar.hidden = tick == 8
                if (combined) {
                    protocol.update()
                } else {
                    protocol.worldEntityInfoProtocol.update()
                    protocol.playerInfoProtocol.update()
                    protocol.npcInfoProtocol.update()
                }
                for (viewer in players) {
                    val root = viewer.getPackets().rootWorldInfoPackets
                    val player = checkNotNull(root.playerInfo.getOrNull())
                    val npc = checkNotNull(root.npcInfo.getOrNull())
                    val world = checkNotNull(root.worldEntityInfo.getOrNull())
                    result.add(ByteBufUtil.hexDump(player.content()))
                    result.add(ByteBufUtil.hexDump(npc.content()))
                    result.add(ByteBufUtil.hexDump(world.content()))
                    player.consume()
                    player.release()
                    npc.consume()
                    npc.release()
                    world.consume()
                    world.release()
                }
                if (combined) {
                    val count = counter.getLong(protocol) - previous
                    when (tick) {
                        3, 4, 7 -> assertEquals(128L, count)
                        5 -> assertEquals(if (UpdateBackend.selected == UpdateBackend.GPU) 128L else 112L, count)
                        6 -> assertEquals(if (UpdateBackend.selected == UpdateBackend.GPU) 128L else 0L, count)
                        8 -> assertEquals(if (UpdateBackend.selected == UpdateBackend.GPU) 128L else 16L, count)
                    }
                }
            }
        } finally {
            players.forEach(protocol::dealloc)
            drainInfoPacketRecycler(protocol::update)
            allocator.assertAllBuffersReleased()
        }
        return result
    }
}
