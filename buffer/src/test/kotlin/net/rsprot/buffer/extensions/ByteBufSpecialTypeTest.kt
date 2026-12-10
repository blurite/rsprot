package net.rsprot.buffer.extensions

import io.netty.buffer.ByteBuf
import net.rsprot.buffer.JagByteBuf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ByteBufSpecialTypeTest {
    @Test
    fun `test g8`() {
        val buffer = buffer()
        buffer.p8(0x123456789ABCDEFAL)
        buffer.p8(-0x123456789ABCDEFAL)
        buffer.p8(-1L)
        assertEquals(0x123456789ABCDEFAL, buffer.g8())
        assertEquals(-0x123456789ABCDEFAL, buffer.g8())
        assertEquals(-1L, buffer.g8())
    }

    @Test
    fun `test g8 alt1`() {
        assertG8Alt(
            positiveBytes = 0x67452301_EFCDAB89L,
            negativeBytes = 0x67452381_EFCDAB89L,
            readByteBuf = ByteBuf::g8Alt1,
            readJagByteBuf = JagByteBuf::g8Alt1,
        )
    }

    @Test
    fun `test g8 alt2`() {
        assertG8Alt(
            positiveBytes = 0x45670123_CDEF89ABL,
            negativeBytes = 0x45678123_CDEF89ABL,
            readByteBuf = ByteBuf::g8Alt2,
            readJagByteBuf = JagByteBuf::g8Alt2,
        )
    }

    @Test
    fun `test g8 alt3`() {
        assertG8Alt(
            positiveBytes = 0x23016745_AB89EFCDL,
            negativeBytes = 0x23816745_AB89EFCDL,
            readByteBuf = ByteBuf::g8Alt3,
            readJagByteBuf = JagByteBuf::g8Alt3,
        )
    }

    private fun assertG8Alt(
        positiveBytes: Long,
        negativeBytes: Long,
        readByteBuf: ByteBuf.() -> Long,
        readJagByteBuf: JagByteBuf.() -> Long,
    ) {
        val positive = 0x01234567_89ABCDEFL
        val negative = 0x81234567_89ABCDEFuL.toLong()
        val buffer = buffer()
        buffer.writeLong(positiveBytes)
        buffer.writeLong(negativeBytes)
        assertEquals(positive, buffer.readByteBuf())
        assertEquals(negative, buffer.readByteBuf())
        assertEquals(0, buffer.readableBytes())

        buffer.readerIndex(0)
        val jagBuffer = JagByteBuf(buffer)
        assertEquals(positive, jagBuffer.readJagByteBuf())
        assertEquals(negative, jagBuffer.readJagByteBuf())
        assertEquals(0, jagBuffer.readableBytes())
    }

    @Test
    fun `test p8 alt1`() {
        assertP8Alt(
            expectedBytes = 0x67452381_EFCDAB89L,
            writeByteBuf = ByteBuf::p8Alt1,
            writeJagByteBuf = JagByteBuf::p8Alt1,
            readByteBuf = ByteBuf::g8Alt1,
            readJagByteBuf = JagByteBuf::g8Alt1,
        )
    }

    @Test
    fun `test p8 alt2`() {
        assertP8Alt(
            expectedBytes = 0x45678123_CDEF89ABL,
            writeByteBuf = ByteBuf::p8Alt2,
            writeJagByteBuf = JagByteBuf::p8Alt2,
            readByteBuf = ByteBuf::g8Alt2,
            readJagByteBuf = JagByteBuf::g8Alt2,
        )
    }

    @Test
    fun `test p8 alt3`() {
        assertP8Alt(
            expectedBytes = 0x23816745_AB89EFCDL,
            writeByteBuf = ByteBuf::p8Alt3,
            writeJagByteBuf = JagByteBuf::p8Alt3,
            readByteBuf = ByteBuf::g8Alt3,
            readJagByteBuf = JagByteBuf::g8Alt3,
        )
    }

    private fun assertP8Alt(
        expectedBytes: Long,
        writeByteBuf: ByteBuf.(Long) -> ByteBuf,
        writeJagByteBuf: JagByteBuf.(Long) -> JagByteBuf,
        readByteBuf: ByteBuf.() -> Long,
        readJagByteBuf: JagByteBuf.() -> Long,
    ) {
        val value = 0x81234567_89ABCDEFuL.toLong()
        val buffer = buffer()
        val jagBuffer = JagByteBuf(buffer)
        buffer.writeByteBuf(value)
        jagBuffer.writeJagByteBuf(value)
        assertEquals(expectedBytes, buffer.readLong())
        assertEquals(expectedBytes, buffer.readLong())
        assertEquals(0, buffer.readableBytes())

        buffer.readerIndex(0)
        assertEquals(value, buffer.readByteBuf())
        assertEquals(value, jagBuffer.readJagByteBuf())
        assertEquals(0, buffer.readableBytes())
    }

    @Test
    fun `test g4f`() {
        val buffer = buffer()
        buffer.p4f(0.0F)
        buffer.p4f(1.1F)
        buffer.p4f(3.4028235E38F)
        assertEquals(0F, buffer.g4f())
        assertEquals(1.1F, buffer.g4f())
        assertEquals(3.4028235E38F, buffer.g4f())
    }

    @Test
    fun `test g8d`() {
        val buffer = buffer()
        buffer.p8d(0.0)
        buffer.p8d(1.1)
        buffer.p8d(1.7976931348623157E+308)
        assertEquals(0.0, buffer.g8d())
        assertEquals(1.1, buffer.g8d())
        assertEquals(1.7976931348623157E+308, buffer.g8d())
    }

    @Test
    fun `test gboolean`() {
        val buffer = buffer()
        buffer.pboolean(false)
        buffer.pboolean(true)
        assertEquals(false, buffer.gboolean())
        assertEquals(true, buffer.gboolean())
        assertTrue(!buffer.isReadable)
    }

    @Test
    fun `test gjstr`() {
        val buffer = buffer()
        buffer.pjstr("Hello world")
        assertEquals("Hello world", buffer.gjstr())
        assertTrue(!buffer.isReadable)
    }

    @Test
    fun `test fastgjstr`() {
        val buffer = buffer()
        buffer.pjstr("Hello world")
        assertEquals("Hello world", buffer.gjstrnull())
        assertTrue(!buffer.isReadable)
    }

    @Test
    fun `test gjstr2`() {
        val buffer = buffer()
        buffer.pjstr2("Hello world")
        assertEquals("Hello world", buffer.gjstr2())
        assertTrue(!buffer.isReadable)
    }

    @Test
    fun `test midiVarLen`() {
        val buffer = buffer()
        buffer.pMidiVarLen(0)
        buffer.pMidiVarLen(0xF)
        buffer.pMidiVarLen(0xFF)
        buffer.pMidiVarLen(0xFFFF)
        buffer.pMidiVarLen(0xFFFFFF)
        buffer.pMidiVarLen(0x7FFFFFFF)
        buffer.pMidiVarLen(-1)
        buffer.pMidiVarLen(-0xFFFFFF)
        buffer.pMidiVarLen(-0x7FFFFFFF)
        assertEquals(0, buffer.gMidiVarLen())
        assertEquals(0xF, buffer.gMidiVarLen())
        assertEquals(0xFF, buffer.gMidiVarLen())
        assertEquals(0xFFFF, buffer.gMidiVarLen())
        assertEquals(0xFFFFFF, buffer.gMidiVarLen())
        assertEquals(0x7FFFFFFF, buffer.gMidiVarLen())
        assertEquals(-1, buffer.gMidiVarLen())
        assertEquals(-0xFFFFFF, buffer.gMidiVarLen())
        assertEquals(-0x7FFFFFFF, buffer.gMidiVarLen())
        assertTrue(!buffer.isReadable)
    }

    @Test
    fun `test gvarint2`() {
        val buffer = buffer()
        buffer.pVarInt2(0)
        buffer.pVarInt2(0xF)
        buffer.pVarInt2(0xFF)
        buffer.pVarInt2(0xFFFF)
        buffer.pVarInt2(0xFFFFFF)
        buffer.pVarInt2(0x7FFFFFFF)
        buffer.pVarInt2(-1)
        buffer.pVarInt2(-0xFFFFFF)
        buffer.pVarInt2(-0x7FFFFFFF)
        assertEquals(0, buffer.gVarInt2())
        assertEquals(0xF, buffer.gVarInt2())
        assertEquals(0xFF, buffer.gVarInt2())
        assertEquals(0xFFFF, buffer.gVarInt2())
        assertEquals(0xFFFFFF, buffer.gVarInt2())
        assertEquals(0x7FFFFFFF, buffer.gVarInt2())
        assertEquals(-1, buffer.gVarInt2())
        assertEquals(-0xFFFFFF, buffer.gVarInt2())
        assertEquals(-0x7FFFFFFF, buffer.gVarInt2())
        assertTrue(!buffer.isReadable)
    }

    @Test
    fun `test gvarint2s`() {
        val buffer = buffer()
        buffer.pVarInt2s(0)
        buffer.pVarInt2s(0xF)
        buffer.pVarInt2s(0xFF)
        buffer.pVarInt2s(0xFFFF)
        buffer.pVarInt2s(0xFFFFFF)
        buffer.pVarInt2s(0x7FFFFFFF)
        buffer.pVarInt2s(-1)
        buffer.pVarInt2s(-0xFFFFFF)
        buffer.pVarInt2s(-0x7FFFFFFF)
        buffer.pType(1)
        buffer.pType(250)
        buffer.pType(252)
        buffer.pType(253)
        buffer.pType(1000)
        assertEquals(0, buffer.gVarInt2s())
        assertEquals(0xF, buffer.gVarInt2s())
        assertEquals(0xFF, buffer.gVarInt2s())
        assertEquals(0xFFFF, buffer.gVarInt2s())
        assertEquals(0xFFFFFF, buffer.gVarInt2s())
        assertEquals(0x7FFFFFFF, buffer.gVarInt2s())
        assertEquals(-1, buffer.gVarInt2s())
        assertEquals(-0xFFFFFF, buffer.gVarInt2s())
        assertEquals(-0x7FFFFFFF, buffer.gVarInt2s())
        assertEquals(1, buffer.gType())
        assertEquals(250, buffer.gType())
        assertEquals(252, buffer.gType())
        assertEquals(253, buffer.gType())
        assertEquals(1000, buffer.gType())
        assertTrue(!buffer.isReadable)
    }
}
