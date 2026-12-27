package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.ByteBufAllocator
import io.netty.buffer.Unpooled
import io.netty.buffer.UnpooledByteBufAllocator
import net.rsprot.compression.HuffmanCodec
import net.rsprot.compression.provider.DefaultHuffmanCodecProvider
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.game.outgoing.codec.npcinfo.DesktopLowResolutionChangeEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.writer.NpcAvatarExtendedInfoDesktopWriter
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.writer.PlayerAvatarExtendedInfoDesktopWriter
import net.rsprot.protocol.game.outgoing.codec.worldentity.DesktopWorldEntityResolutionChangeEncoder
import net.rsprot.protocol.game.outgoing.codec.worldentity.extendedinfo.WorldEntityAvatarExtendedInfoDesktopWriter
import net.rsprot.protocol.game.outgoing.info.filter.DefaultExtendedInfoFilter
import net.rsprot.protocol.game.outgoing.info.npcinfo.DeferredNpcInfoProtocolSupplier
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatarFactory
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatarFilter
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcInfoProtocol
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerAvatarFactory
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerInfoProtocol
import net.rsprot.protocol.game.outgoing.info.worker.DefaultProtocolWorker
import net.rsprot.protocol.game.outgoing.info.worker.ProtocolWorker
import net.rsprot.protocol.game.outgoing.info.worldentityinfo.WorldEntityAvatarFactory
import net.rsprot.protocol.game.outgoing.info.worldentityinfo.WorldEntityAvatarFilter
import net.rsprot.protocol.game.outgoing.info.worldentityinfo.WorldEntityProtocol
import net.rsprot.protocol.internal.RSProtFlags
import net.rsprot.protocol.internal.client.ClientTypeMap
import net.rsprot.protocol.internal.game.outgoing.info.util.ZoneIndexStorage
import kotlin.test.assertEquals

internal fun generateNpcAvatarFactory(
    allocator: ByteBufAllocator,
    storage: ZoneIndexStorage,
    protocolSupplier: DeferredNpcInfoProtocolSupplier = DeferredNpcInfoProtocolSupplier(),
): NpcAvatarFactory {
    return NpcAvatarFactory(
        allocator,
        DefaultExtendedInfoFilter(),
        listOf(NpcAvatarExtendedInfoDesktopWriter()),
        DefaultHuffmanCodecProvider(createHuffmanCodec()),
        storage,
        protocolSupplier,
    )
}

internal fun generateInfoProtocols(
    allocator: ByteBufAllocator,
    npcIndexStorage: ZoneIndexStorage = ZoneIndexStorage(ZoneIndexStorage.NPC_CAPACITY),
    npcAvatarFactory: NpcAvatarFactory = generateNpcAvatarFactory(allocator, npcIndexStorage),
): InfoProtocols = generateInfoProtocolContext(allocator, npcIndexStorage, npcAvatarFactory).protocols

internal data class TestInfoProtocolContext(
    val protocols: InfoProtocols,
    val worldEntityAvatarFactory: WorldEntityAvatarFactory,
)

internal fun generateInfoProtocolContext(
    allocator: ByteBufAllocator,
    npcIndexStorage: ZoneIndexStorage = ZoneIndexStorage(ZoneIndexStorage.NPC_CAPACITY),
    npcAvatarFactory: NpcAvatarFactory = generateNpcAvatarFactory(allocator, npcIndexStorage),
    playerProtocolWorker: ProtocolWorker = DefaultProtocolWorker(),
    worldEntityAvatarFilter: WorldEntityAvatarFilter? = null,
    npcFilter: NpcAvatarFilter? = null,
    protocolSupplier: DeferredNpcInfoProtocolSupplier = DeferredNpcInfoProtocolSupplier(),
): TestInfoProtocolContext {
    val encoders =
        ClientTypeMap.of(
            listOf(DesktopLowResolutionChangeEncoder()),
            OldSchoolClientType.COUNT,
        ) {
            it.clientType
        }
    val npcInfoProtocol =
        NpcInfoProtocol(
            allocator,
            encoders,
            npcAvatarFactory,
            { _, e ->
                e.printStackTrace()
            },
            zoneIndexStorage = npcIndexStorage,
            filter = npcFilter,
        )
    protocolSupplier.supply(npcInfoProtocol)

    val worldEntityStorage = ZoneIndexStorage(ZoneIndexStorage.WORLDENTITY_CAPACITY)
    val worldEntityAvatarFactory =
        WorldEntityAvatarFactory(
            allocator,
            worldEntityStorage,
            listOf(WorldEntityAvatarExtendedInfoDesktopWriter()),
            DefaultHuffmanCodecProvider(createHuffmanCodec()),
        )
    val worldEntityInfoProtocol =
        WorldEntityProtocol(
            allocator,
            exceptionHandler = { _, _ ->
            },
            factory = worldEntityAvatarFactory,
            resolutionChangeEncoders =
                ClientTypeMap.of(
                    listOf(DesktopWorldEntityResolutionChangeEncoder()),
                    OldSchoolClientType.COUNT,
                ) {
                    it.clientType
                },
            zoneIndexStorage = worldEntityStorage,
            filter = worldEntityAvatarFilter,
        )

    val playerAvatarFactory =
        PlayerAvatarFactory(
            allocator,
            DefaultExtendedInfoFilter(),
            listOf(PlayerAvatarExtendedInfoDesktopWriter()),
            DefaultHuffmanCodecProvider(createHuffmanCodec()),
        )
    val playerInfoProtocol =
        PlayerInfoProtocol(
            allocator,
            playerProtocolWorker,
            playerAvatarFactory,
        )
    return TestInfoProtocolContext(
        protocols =
            InfoProtocols(
                playerInfoProtocol,
                npcInfoProtocol,
                worldEntityInfoProtocol,
            ),
        worldEntityAvatarFactory = worldEntityAvatarFactory,
    )
}

private fun createHuffmanCodec(): HuffmanCodec {
    val resource = PlayerInfoTest::class.java.getResourceAsStream("huffman.dat")
    checkNotNull(resource) {
        "huffman.dat could not be found"
    }
    val buffer = Unpooled.wrappedBuffer(resource.use { it.readBytes() })
    return try {
        HuffmanCodec.create(buffer)
    } finally {
        buffer.release()
    }
}

internal fun drainInfoPacketRecycler(update: () -> Unit) {
    // With no observers left, empty ticks let the recycler expire unclaimed packets.
    repeat(RSProtFlags.byteBufRecyclerCycleThreshold + 1) {
        update()
    }
}

internal fun UnpooledByteBufAllocator.assertAllBuffersReleased() {
    val metric = metric()
    assertEquals(0L, metric.usedHeapMemory() + metric.usedDirectMemory(), "Unreleased info buffer bytes")
}
