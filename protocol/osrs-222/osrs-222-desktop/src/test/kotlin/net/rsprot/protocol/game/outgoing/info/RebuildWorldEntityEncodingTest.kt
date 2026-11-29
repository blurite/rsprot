package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import io.netty.buffer.UnpooledByteBufAllocator
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprot.compression.HuffmanCodec
import net.rsprot.compression.provider.DefaultHuffmanCodecProvider
import net.rsprot.crypto.cipher.NopStreamCipher
import net.rsprot.crypto.xtea.XteaKey
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.game.outgoing.codec.map.RebuildWorldEntityV1Encoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.writer.PlayerAvatarExtendedInfoDesktopWriter
import net.rsprot.protocol.game.outgoing.info.filter.DefaultExtendedInfoFilter
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerAvatarFactory
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerInfoProtocol
import net.rsprot.protocol.game.outgoing.info.worker.DefaultProtocolWorker
import net.rsprot.protocol.game.outgoing.map.RebuildWorldEntityV1
import net.rsprot.protocol.game.outgoing.map.util.RebuildRegionZone
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RebuildWorldEntityEncodingTest {
    @Test
    fun `revision 222 original prot includes entity index GPI and XTEAs`() {
        val resource = checkNotNull(javaClass.getResourceAsStream("huffman.dat"))
        val huffmanBuffer = Unpooled.wrappedBuffer(resource.use { it.readBytes() })
        val huffman =
            try {
                HuffmanCodec.create(huffmanBuffer)
            } finally {
                huffmanBuffer.release()
            }
        val allocator = UnpooledByteBufAllocator.DEFAULT
        val factory =
            PlayerAvatarFactory(
                allocator,
                DefaultExtendedInfoFilter(),
                listOf(PlayerAvatarExtendedInfoDesktopWriter()),
                DefaultHuffmanCodecProvider(huffman),
            )
        val protocol = PlayerInfoProtocol(allocator, DefaultProtocolWorker(), factory)
        val playerInfo = protocol.alloc(1, OldSchoolClientType.DESKTOP)
        val buffer = Unpooled.buffer()
        try {
            playerInfo.updateCoord(0, 3200, 3208)
            playerInfo.allocateWorld(7)
            val message =
                RebuildWorldEntityV1(
                    index = 7,
                    baseX = 3200,
                    baseZ = 3208,
                    sizeX = 1,
                    sizeZ = 1,
                    zoneProvider = { _, _, _, level ->
                        if (level == 0) RebuildRegionZone(8, 16, 0, 0, XteaKey(1, 2, 3, 4)) else null
                    },
                    playerInfo = playerInfo,
                )
            val expectedGpi = ByteArray(message.gpiInitBlock.readableBytes())
            message.gpiInitBlock.getBytes(message.gpiInitBlock.readerIndex(), expectedGpi)
            val encoder = RebuildWorldEntityV1Encoder()
            encoder.encode(NopStreamCipher, buffer.toJagByteBuf(), message)

            assertEquals(GameServerProt.REBUILD_WORLDENTITY_V1, encoder.prot)
            assertEquals(7, buffer.readUnsignedShort())
            assertEquals(3200, buffer.readUnsignedShort())
            assertEquals(3208, buffer.readUnsignedShort())
            val actualGpi = ByteArray(expectedGpi.size)
            buffer.readBytes(actualGpi)
            assertContentEquals(expectedGpi, actualGpi)
            assertEquals("00018040100000000001000000020000000300000004", ByteBufUtil.hexDump(buffer.readSlice(22)))
            assertFalse(buffer.isReadable)
            assertEquals(0, message.gpiInitBlock.refCnt())
        } finally {
            buffer.release()
            protocol.dealloc(playerInfo)
        }
    }
}
