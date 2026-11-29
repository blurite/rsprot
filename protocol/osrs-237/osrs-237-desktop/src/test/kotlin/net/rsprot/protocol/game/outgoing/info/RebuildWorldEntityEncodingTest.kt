@file:Suppress("DEPRECATION")

package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprot.crypto.cipher.NopStreamCipher
import net.rsprot.crypto.xtea.XteaKey
import net.rsprot.protocol.game.outgoing.codec.map.RebuildWorldEntityV1Encoder
import net.rsprot.protocol.game.outgoing.codec.map.RebuildWorldEntityV2Encoder
import net.rsprot.protocol.game.outgoing.map.RebuildWorldEntityV1
import net.rsprot.protocol.game.outgoing.map.RebuildWorldEntityV2
import net.rsprot.protocol.game.outgoing.map.util.RebuildRegionZone
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RebuildWorldEntityEncodingTest {
    @Test
    fun `revision 237 original prot preserves its revision-specific header and XTEAs`() {
        val message =
            RebuildWorldEntityV1(
                baseX = 3200,
                baseZ = 3208,
                sizeX = 1,
                sizeZ = 1,
            ) { _, _, level ->
                if (level == 0) RebuildRegionZone(8, 16, 0, 0, XteaKey(1, 2, 3, 4)) else null
            }
        val encoder = RebuildWorldEntityV1Encoder()
        val buffer = Unpooled.buffer()
        try {
            encoder.encode(NopStreamCipher, buffer.toJagByteBuf(), message)
            assertEquals(GameServerProt.REBUILD_WORLDENTITY_V1, encoder.prot)
            assertEquals(3200, buffer.readUnsignedShort())
            assertEquals(3208, buffer.readUnsignedShort())
            assertEquals("00018040100000000001000000020000000300000004", ByteBufUtil.hexDump(buffer.readSlice(22)))
            assertFalse(buffer.isReadable)
        } finally {
            buffer.release()
        }
    }

    @Test
    fun `revision 237 V2 preserves the region payload without XTEAs`() {
        val message =
            RebuildWorldEntityV2(
                baseX = 3200,
                baseZ = 3208,
                sizeX = 1,
                sizeZ = 1,
            ) { zoneX, zoneZ, level ->
                assertEquals(400, zoneX)
                assertEquals(401, zoneZ)
                if (level == 0) RebuildRegionZone(8, 16, 0, 0, XteaKey(1, 2, 3, 4)) else null
            }
        val encoder = RebuildWorldEntityV2Encoder()
        val buffer = Unpooled.buffer()
        try {
            encoder.encode(NopStreamCipher, buffer.toJagByteBuf(), message)
            assertEquals(GameServerProt.REBUILD_WORLDENTITY_V2, encoder.prot)
            assertEquals(3200, buffer.readUnsignedShort())
            assertEquals(3208, buffer.readUnsignedShort())
            assertEquals("000180401000", ByteBufUtil.hexDump(buffer.readSlice(6)))
            assertFalse(buffer.isReadable)
        } finally {
            buffer.release()
        }
    }
}
