package net.rsprot.protocol.binary

import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufAllocator
import io.netty.buffer.UnpooledByteBufAllocator
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BinaryHeaderTest {
    private val header =
        BinaryHeader(
            path = Path.of("capture.bin"),
            headerVersion = 1,
            revision = 243,
            subRevision = 0,
            clientType = 0,
            platformType = 0,
            timestamp = 1,
            worldId = 1,
            worldFlags = 0,
            worldLocation = 0,
            worldHost = "localhost",
            worldActivity = "test",
            localPlayerIndex = 1,
            accountHash = ByteArray(32),
            clientName = "test",
            js5MasterIndex = byteArrayOf(1),
        )

    @Test
    fun `releases the buffer when encoding throws`() {
        val defaultAllocator = UnpooledByteBufAllocator.DEFAULT
        val constrainedBuffer = defaultAllocator.directBuffer(8, 8)
        val allocator =
            object : ByteBufAllocator by defaultAllocator {
                override fun buffer(initialCapacity: Int): ByteBuf = constrainedBuffer
            }
        try {
            assertFailsWith<IndexOutOfBoundsException> { header.encode(allocator) }
            assertEquals(0, constrainedBuffer.refCnt())
        } finally {
            if (constrainedBuffer.refCnt() > 0) {
                constrainedBuffer.release()
            }
        }
    }

    @Test
    fun `the capture owns a successfully encoded header`() {
        val buffer = header.encode(UnpooledByteBufAllocator.DEFAULT)
        BinaryBlob(header, BinaryStream(buffer)).use {
            assertEquals(1, buffer.refCnt())
            assertEquals(header.headerVersion, buffer.getInt(0))
        }
        assertEquals(0, buffer.refCnt())
    }
}
