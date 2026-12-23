package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.ByteBuf
import io.netty.buffer.UnpooledByteBufAllocator
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatar
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatarFactory
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcInfo
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcInfoLargeV5
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcInfoSmallV5
import net.rsprot.protocol.internal.game.outgoing.info.CoordGrid
import net.rsprot.protocol.internal.game.outgoing.info.util.ZoneIndexStorage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.random.Random
import kotlin.test.assertEquals

class NpcInfoTest {
    private val allocator = UnpooledByteBufAllocator(true)
    private val avatars = mutableListOf<NpcAvatar>()
    private lateinit var infoProtocols: InfoProtocols
    private lateinit var client: NpcInfoClient
    private val random: Random = Random(0)
    private lateinit var serverNpcs: List<Npc>
    private lateinit var localNpcInfo: NpcInfo
    private var localPlayerCoord = CoordGrid(0, 3207, 3207)
    private lateinit var factory: NpcAvatarFactory
    private lateinit var infos: Infos

    @BeforeEach
    fun initialize() {
        this.client = NpcInfoClient()
        val storage =
            ZoneIndexStorage(
                ZoneIndexStorage.NPC_CAPACITY,
            )
        this.factory = generateNpcAvatarFactory(allocator, storage)
        this.infoProtocols = generateInfoProtocols(allocator, storage, factory)
        this.infos = infoProtocols.alloc(500, OldSchoolClientType.DESKTOP)
        this.localNpcInfo = infos.npcInfo
    }

    @AfterEach
    fun tearDown() {
        if (::infos.isInitialized) {
            infoProtocols.dealloc(infos)
        }
        for (avatar in avatars) {
            factory.release(avatar)
        }
        if (::infoProtocols.isInitialized) {
            drainInfoPacketRecycler(infoProtocols.npcInfoProtocol::update)
        }
        allocator.assertAllBuffersReleased()
    }

    private fun tick() {
        infos.updateRootCoord(
            localPlayerCoord.level,
            localPlayerCoord.x,
            localPlayerCoord.z,
        )
        infos.updateRootBuildAreaCenteredOnPlayer(
            localPlayerCoord.x,
            localPlayerCoord.z,
        )
        infoProtocols.npcInfoProtocol.update()
    }

    private fun backingBuffer(): ByteBuf {
        val packet = this.localNpcInfo.internalPacketResult(NpcInfo.ROOT_WORLD).getOrNull()!!
        packet.markConsumed()
        return when (packet) {
            is NpcInfoSmallV5 -> packet.content()
            is NpcInfoLargeV5 -> packet.content()
            else -> throw IllegalStateException("Unknown npc info packet!")
        }
    }

    @Test
    fun `adding npcs to high resolution`() {
        this.serverNpcs = createPhantomNpcs(factory)
        tick()
        val buffer = backingBuffer()
        client.decode(buffer, false, localPlayerCoord)
        for (index in client.cachedNpcs.indices) {
            val clientNpc = client.cachedNpcs[index] ?: continue
            val serverNpc = this.serverNpcs[index]
            assertEquals(serverNpc.coordGrid, clientNpc.coord)
            assertEquals(serverNpc.index, clientNpc.index)
            assertEquals(serverNpc.id, clientNpc.id)
        }
    }

    @Test
    fun `npc visibility uses the nearest tile of its footprint`() {
        val npc = factory.alloc(0, 1, 0, 3200, 3200, size = 4).also(avatars::add)

        fun checkVisibility(
            dx: Int,
            dz: Int,
            visible: Boolean,
        ) {
            localPlayerCoord = CoordGrid(0, 3200 + dx, 3200 + dz)
            tick()
            client.decode(backingBuffer(), false, localPlayerCoord)
            assertEquals(visible, client.cachedNpcs[0] != null, "Player offset ($dx, $dz)")
        }

        checkVisibility(18, 18, true)
        assertEquals(CoordGrid(0, 3200, 3200), client.cachedNpcs[0]?.coord)
        checkVisibility(18, 0, true)
        assertEquals(0, client.deletedNpcCount)
        checkVisibility(19, 0, false)
        checkVisibility(0, 18, true)
        checkVisibility(0, 19, false)
        checkVisibility(-15, -15, true)
        checkVisibility(-16, 0, false)
        checkVisibility(0, -16, false)
        checkVisibility(16, 0, true)
        npc.setSize(1)
        checkVisibility(16, 0, false)
    }

    @Test
    fun `small npc info limits footprint visibility to 31 tiles`() {
        avatars += factory.alloc(0, 1, 0, 3176, 3207, renderDistance = 30, size = 4)
        avatars += factory.alloc(1, 1, 0, 3175, 3207, renderDistance = 30, size = 4)
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(1, client.npcSlotCount)
        assertEquals(CoordGrid(0, 3176, 3207), client.cachedNpcs[0]?.coord)
    }

    @Test
    fun `large npc info limits footprint visibility to 127 tiles`() {
        localNpcInfo.setZoneSearchRadius(16)
        localNpcInfo.setRenderDistance(126)
        avatars += factory.alloc(0, 1, 0, 3080, 3207, size = 4)
        avatars += factory.alloc(1, 1, 0, 3079, 3207, size = 4)
        avatars += factory.alloc(2, 1, 0, 3207, 3335, renderDistance = 128)
        infos.updateRootCoord(0, localPlayerCoord.x, localPlayerCoord.z)
        infos.updateRootBuildArea(380, 380, 41, 41)
        infoProtocols.npcInfoProtocol.update()
        client.decode(backingBuffer(), true, localPlayerCoord)
        assertEquals(1, client.npcSlotCount)
        assertEquals(CoordGrid(0, 3080, 3207), client.cachedNpcs[0]?.coord)
    }

    @Test
    fun `removing npcs from high resolution`() {
        this.serverNpcs = createPhantomNpcs(factory)
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)

        this.localPlayerCoord = CoordGrid(0, 2000, 2000)
        infos.updateRootCoord(
            localPlayerCoord.level,
            localPlayerCoord.x,
            localPlayerCoord.z,
        )
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(0, client.npcSlotCount)
    }

    @Test
    fun `single npc walking`() {
        serverNpcs = createSingleNpc(factory)
        // Skip everyone but the first entry
        val npc = serverNpcs.first()
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(1, client.npcSlotCount)
        val clientNpc = checkNotNull(client.cachedNpcs[client.npcSlot[0]])
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)

        npc.avatar.walk(0, 1)
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)
    }

    @Test
    fun `single npc crawling`() {
        serverNpcs = createSingleNpc(factory)
        // Skip everyone but the first entry
        val npc = serverNpcs.first()
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(1, client.npcSlotCount)
        val clientNpc = checkNotNull(client.cachedNpcs[client.npcSlot[0]])
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)

        npc.avatar.crawl(0, 1)
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)
    }

    @Test
    fun `single npc running`() {
        serverNpcs = createSingleNpc(factory)
        // Skip everyone but the first entry
        val npc = serverNpcs.first()
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(1, client.npcSlotCount)
        val clientNpc = checkNotNull(client.cachedNpcs[client.npcSlot[0]])
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)

        npc.avatar.walk(0, 1)
        npc.avatar.walk(0, 1)
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)
    }

    @Test
    fun `single npc telejumping`() {
        serverNpcs = createSingleNpc(factory)
        // Skip everyone but the first entry
        val npc = serverNpcs.first()
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(1, client.npcSlotCount)
        var clientNpc = checkNotNull(client.cachedNpcs[client.npcSlot[0]])
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)

        npc.avatar.teleport(
            localPlayerCoord.level,
            localPlayerCoord.x + 10,
            localPlayerCoord.z + 10,
            true,
        )
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        // Re-obtain the instance as teleporting is equal to removal + adding
        clientNpc = checkNotNull(client.cachedNpcs[client.npcSlot[0]])
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)
    }

    @Test
    fun `single npc teleporting`() {
        serverNpcs = createSingleNpc(factory)
        // Skip everyone but the first entry
        val npc = serverNpcs.first()
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(1, client.npcSlotCount)
        var clientNpc = checkNotNull(client.cachedNpcs[client.npcSlot[0]])
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)

        npc.avatar.teleport(
            localPlayerCoord.level,
            localPlayerCoord.x + 10,
            localPlayerCoord.z + 10,
            false,
        )
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        // Re-obtain the instance as teleporting is equal to removal + adding
        clientNpc = checkNotNull(client.cachedNpcs[client.npcSlot[0]])
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)
    }

    @Test
    fun `single npc overhead chat`() {
        serverNpcs = createSingleNpc(factory)
        // Skip everyone but the first entry
        val npc = serverNpcs.first()
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(1, client.npcSlotCount)
        val clientNpc = checkNotNull(client.cachedNpcs[client.npcSlot[0]])
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)

        npc.avatar.extendedInfo.setSay("Hello world")
        tick()
        client.decode(backingBuffer(), false, localPlayerCoord)
        assertEquals(npc.id, clientNpc.id)
        assertEquals(npc.index, clientNpc.index)
        assertEquals(npc.coordGrid, clientNpc.coord)
        assertEquals("Hello world", clientNpc.overheadChat)
    }

    private fun createPhantomNpcs(factory: NpcAvatarFactory): List<Npc> {
        val npcs = ArrayList<Npc>(500)
        for (index in 0..<500) {
            val x = random.nextInt(3200, 3213)
            val z = random.nextInt(3200, 3213)
            val id = (index * x * z) and 0x3FFF
            val coord = CoordGrid(0, x, z)
            npcs +=
                Npc(
                    index,
                    id,
                    factory.alloc(
                        index,
                        id,
                        coord.level,
                        coord.x,
                        coord.z,
                    ).also(avatars::add),
                )
        }
        return npcs
    }

    private fun createSingleNpc(factory: NpcAvatarFactory): List<Npc> {
        val npcs = ArrayList<Npc>(1)
        val x = random.nextInt(3200, 3213)
        val z = random.nextInt(3200, 3213)
        val coord = CoordGrid(0, x, z)
        npcs +=
            Npc(
                0,
                0,
                factory.alloc(
                    0,
                    0,
                    coord.level,
                    coord.x,
                    coord.z,
                ).also(avatars::add),
            )
        return npcs
    }

    private data class Npc(
        val index: Int,
        val id: Int,
        val avatar: NpcAvatar,
    ) {
        val coordGrid: CoordGrid
            get() = avatar.getCoordGrid()

        override fun toString(): String =
            "Npc(" +
                "index=$index, " +
                "id=$id, " +
                "coordGrid=${avatar.getCoordGrid()}" +
                ")"
    }

    private companion object {
        private fun NpcAvatar.getCoordGrid(): CoordGrid = CoordGrid(level(), x(), z())
    }
}
