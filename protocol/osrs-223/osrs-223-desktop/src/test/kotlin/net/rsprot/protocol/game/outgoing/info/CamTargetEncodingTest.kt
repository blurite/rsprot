@file:Suppress("DEPRECATION")

package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprot.crypto.cipher.NopStreamCipher
import net.rsprot.protocol.game.outgoing.camera.CamTargetV1
import net.rsprot.protocol.game.outgoing.camera.CamTargetV2
import net.rsprot.protocol.game.outgoing.codec.camera.CamTargetV1Encoder
import net.rsprot.protocol.game.outgoing.codec.camera.CamTargetV2Encoder
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class CamTargetEncodingTest {
    @Test
    fun `revision 223 retains the original three-byte prot`() {
        assertOriginalEncoding(CamTargetV1.PlayerCamTarget(42), "00002a")
        assertOriginalEncoding(CamTargetV1.NpcCamTarget(54321), "01d431")
        assertOriginalEncoding(CamTargetV1.WorldEntityTarget(7), "020007")
    }

    @Test
    fun `revision 223 V2 encodes target before camera-locked player`() {
        assertCamTargetV2Encoding(CamTargetV2.PlayerCamTarget(42), "00002affff")
        assertCamTargetV2Encoding(CamTargetV2.NpcCamTarget(54321), "01d431ffff")
        assertCamTargetV2Encoding(CamTargetV2.WorldEntityTarget(7, 42), "020007002a")
    }

    private fun assertOriginalEncoding(
        target: CamTargetV1.CamTargetType,
        expectedHex: String,
    ) {
        val encoder = CamTargetV1Encoder()
        val buffer = Unpooled.buffer()
        try {
            encoder.encode(NopStreamCipher, buffer.toJagByteBuf(), CamTargetV1(target))
            assertEquals(GameServerProt.CAM_TARGET_V1, encoder.prot)
            val bytes = ByteArray(expectedHex.length / 2)
            buffer.readBytes(bytes)
            assertEquals(expectedHex, ByteBufUtil.hexDump(bytes))
            assertFalse(buffer.isReadable)
        } finally {
            buffer.release()
        }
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
}
