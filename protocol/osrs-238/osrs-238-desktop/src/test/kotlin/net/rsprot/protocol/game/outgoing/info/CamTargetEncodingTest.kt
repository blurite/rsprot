@file:Suppress("DEPRECATION")

package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprot.crypto.cipher.NopStreamCipher
import net.rsprot.protocol.game.outgoing.camera.CamTargetV2
import net.rsprot.protocol.game.outgoing.camera.CamTargetV3
import net.rsprot.protocol.game.outgoing.codec.camera.CamTargetV2Encoder
import net.rsprot.protocol.game.outgoing.codec.camera.CamTargetV3Encoder
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class CamTargetEncodingTest {
    @Test
    fun `revision 238 V2 keeps the world-relative layout`() {
        assertCamTargetV2Encoding(CamTargetV2.PlayerCamTarget(-1, 42), "00ffff002a")
        assertCamTargetV2Encoding(CamTargetV2.NpcCamTarget(7, 54321), "010007d431")
        assertCamTargetV2Encoding(CamTargetV2.WorldEntityTarget(7), "02ffff0007")
    }

    @Test
    fun `revision 238 V3 encodes four-byte targets and coordinates`() {
        assertCamTargetV3Encoding(CamTargetV3.PlayerCamTarget(42), "002a000000")
        assertCamTargetV3Encoding(CamTargetV3.NpcCamTarget(54321), "0131d40000")
        assertCamTargetV3Encoding(CamTargetV3.WorldEntityTarget(7), "0207000000")
        assertCamTargetV3Encoding(CamTargetV3.CoordGridTarget(2, 3200, 3208), "03880c2023")
    }

    private fun assertCamTargetV2Encoding(
        target: CamTargetV2.CamTargetType,
        expectedHex: String,
    ) {
        val encoder = CamTargetV2Encoder()
        val buffer = Unpooled.buffer()
        try {
            encoder.encode(NopStreamCipher, buffer.toJagByteBuf(), CamTargetV2(target))
            assertEquals(GameServerProt.CAM_TARGET_V2, encoder.prot)
            val bytes = ByteArray(expectedHex.length / 2)
            buffer.readBytes(bytes)
            assertEquals(expectedHex, ByteBufUtil.hexDump(bytes))
            assertFalse(buffer.isReadable)
        } finally {
            buffer.release()
        }
    }

    private fun assertCamTargetV3Encoding(
        target: CamTargetV3.CamTargetType,
        expectedHex: String,
    ) {
        val encoder = CamTargetV3Encoder()
        val buffer = Unpooled.buffer()
        try {
            encoder.encode(NopStreamCipher, buffer.toJagByteBuf(), CamTargetV3(target))
            assertEquals(GameServerProt.CAM_TARGET_V3, encoder.prot)
            val bytes = ByteArray(expectedHex.length / 2)
            buffer.readBytes(bytes)
            assertEquals(expectedHex, ByteBufUtil.hexDump(bytes))
            assertFalse(buffer.isReadable)
        } finally {
            buffer.release()
        }
    }
}
