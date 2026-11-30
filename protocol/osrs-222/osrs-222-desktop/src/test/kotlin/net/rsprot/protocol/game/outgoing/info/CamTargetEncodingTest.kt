package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import net.rsprot.buffer.extensions.toJagByteBuf
import net.rsprot.crypto.cipher.NopStreamCipher
import net.rsprot.protocol.game.outgoing.camera.CamTarget
import net.rsprot.protocol.game.outgoing.codec.camera.CamTargetEncoder
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class CamTargetEncodingTest {
    @Test
    fun `revision 222 original prot uses three bytes`() {
        assertOriginalEncoding(CamTarget.PlayerCamTarget(42), "00002a")
        assertOriginalEncoding(CamTarget.NpcCamTarget(54321), "01d431")
        assertOriginalEncoding(CamTarget.WorldEntityTarget(7), "020007")
    }

    private fun assertOriginalEncoding(
        target: CamTarget.CamTargetType,
        expectedHex: String,
    ) {
        val encoder = CamTargetEncoder()
        val buffer = Unpooled.buffer()
        try {
            encoder.encode(NopStreamCipher, buffer.toJagByteBuf(), CamTarget(target))
            assertEquals(GameServerProt.CAM_TARGET, encoder.prot)
            val bytes = ByteArray(expectedHex.length / 2)
            buffer.readBytes(bytes)
            assertEquals(expectedHex, ByteBufUtil.hexDump(bytes))
            assertFalse(buffer.isReadable)
        } finally {
            buffer.release()
        }
    }
}
