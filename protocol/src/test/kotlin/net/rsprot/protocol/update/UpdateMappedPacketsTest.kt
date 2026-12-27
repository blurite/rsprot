package net.rsprot.protocol.update

import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@EnabledIfSystemProperty(named = "net.rsprot.updateBackend", matches = "gpu")
class UpdateMappedPacketsTest {
    @Test
    fun `retained sends survive a second frame and a generic submission`() {
        val input = ByteBuffer.allocateDirect(16 * 1024 * 1024).order(ByteOrder.nativeOrder())
        val actor = 65536 + 2048 * 16
        val list = actor + 16
        input.putInt(0, -1)
        input.putInt(16, list / 4)
        input.putInt(20, 1)
        input.putInt(24, 1)
        input.putInt(28, 1)
        input.putInt(actor, 3)
        val packets = ArrayList<ByteBuf>()

        fun submit(code: Int): Boolean {
            input.putInt(actor + 4, code)
            return UpdateBatch.render(input, list + 4, 1) { frame ->
                packets.add(frame.packet(2, 0))
                if (packets.size == 2) assertTrue(frame.uploadBytes <= 256)
            }
        }
        try {
            assertTrue(submit(4))
            assertTrue(packets.first().isReadOnly)
            assertContentEquals(byteArrayOf(1, 0x80.toByte()), ByteBufUtil.getBytes(packets.first()))
            assertTrue(submit(5))
            assertFalse(submit(6))
            val batch = UpdateBatch()
            val regular = Unpooled.buffer(64)
            try {
                batch.writer(regular).use {
                    it.pBits(32, -1)
                    it.pBits(32, 22)
                }
                batch.finish()
                assertEquals(22, regular.getInt(4))
            } finally {
                regular.release()
            }
            assertContentEquals(byteArrayOf(1, 0x80.toByte()), ByteBufUtil.getBytes(packets.first()))
            packets.removeAt(0).release()
            assertTrue(submit(6))
            assertContentEquals(byteArrayOf(1, 0xA0.toByte()), ByteBufUtil.getBytes(packets.first()))
            assertContentEquals(byteArrayOf(1, 0xC0.toByte()), ByteBufUtil.getBytes(packets.last()))
        } finally {
            packets.forEach { it.release() }
        }
    }
}
