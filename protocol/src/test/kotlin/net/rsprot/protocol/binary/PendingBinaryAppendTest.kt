package net.rsprot.protocol.binary

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.WRITE
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

class PendingBinaryAppendTest {
    @Test
    fun `retry rewrites a partial append at its original offset`(
        @TempDir directory: Path,
    ) {
        val original = byteArrayOf(1, 2)
        val path = Files.write(directory.resolve("capture.bin"), original)
        val bytes = byteArrayOf(3, 4, 5)
        val batch = PendingBinaryAppend(bytes)

        FileChannel.open(path, WRITE, APPEND).use { file ->
            val failingChannel =
                object : SeekableByteChannel by file {
                    override fun write(src: ByteBuffer): Int {
                        file.write(src.slice().limit(1))
                        throw IOException("Interrupted file write")
                    }
                }
            assertFailsWith<IOException> { batch.writeTo(failingChannel) }
        }
        assertContentEquals(original + bytes[0], Files.readAllBytes(path))

        batch.writeTo(path, retryCount = 0)
        assertContentEquals(original + bytes, Files.readAllBytes(path))
    }
}
