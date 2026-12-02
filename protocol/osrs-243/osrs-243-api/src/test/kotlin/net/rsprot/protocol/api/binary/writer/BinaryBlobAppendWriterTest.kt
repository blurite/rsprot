package net.rsprot.protocol.api.binary.writer

import io.netty.buffer.Unpooled
import net.rsprot.protocol.binary.BinaryBlob
import net.rsprot.protocol.binary.BinaryHeader
import net.rsprot.protocol.binary.BinaryStream
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BinaryBlobAppendWriterTest {
    @Test
    fun `a failed append is retried before later packets`(
        @TempDir directory: Path,
    ) {
        val path = directory.resolve("capture").resolve("session.bin")
        val header =
            BinaryHeader(
                path = path,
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
        val headerBytes = byteArrayOf(1, 2, 3)
        val writer = BinaryBlobAppendWriter(retryCount = 1)
        BinaryBlob(header, BinaryStream(Unpooled.buffer().writeBytes(headerBytes))).use { blob ->
            assertFailsWith<IOException> { writer.write(blob) }
            val pendingBytes = blob.readableBytes()

            blob.stream.append(true, 42, 1, Unpooled.buffer(1).writeByte(7))
            val packetBytes = checkNotNull(blob.stream.fullSnapshotOrNull())
            Files.createDirectory(path.parent)
            assertTrue(writer.write(blob))
            assertEquals(0, blob.readableBytes())
            assertTrue(writer.write(blob))
            assertContentEquals(headerBytes + packetBytes, Files.readAllBytes(path))
            assertEquals(headerBytes.size, pendingBytes)
        }
    }
}
