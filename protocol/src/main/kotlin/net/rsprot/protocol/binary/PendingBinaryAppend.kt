package net.rsprot.protocol.binary

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.SYNC
import java.nio.file.StandardOpenOption.WRITE

internal class PendingBinaryAppend(private val bytes: ByteArray) {
    private var startOffset: Long? = null
    val size: Int
        get() = bytes.size

    fun writeTo(
        path: Path,
        retryCount: Int,
    ) {
        var retriesLeft = retryCount
        while (true) {
            try {
                val channel =
                    if (startOffset == null) {
                        FileChannel.open(path, CREATE, WRITE, SYNC, APPEND)
                    } else {
                        FileChannel.open(path, CREATE, WRITE, SYNC)
                    }
                channel.use(::writeTo)
                return
            } catch (cause: IOException) {
                if (retriesLeft <= 0) throw cause
                retriesLeft--
            }
        }
    }

    fun writeTo(channel: SeekableByteChannel) {
        val fileSize = channel.size()
        val offset = startOffset
        if (offset == null) {
            startOffset = fileSize
        } else {
            if (fileSize < offset || fileSize - offset > bytes.size) {
                throw IOException("Binary capture size changed outside the pending append")
            }
            // A failed write can leave a prefix on disk. Rewrite it at the same offset on retry.
            channel.position(offset)
        }
        val source = ByteBuffer.wrap(bytes)
        while (source.hasRemaining()) {
            channel.write(source)
        }
    }
}
