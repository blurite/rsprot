package net.rsprot.protocol.binary

/**
 * A class for holding .bin file header and stream of packets.
 * @property header the header of the binary file.
 * @property stream the stream of unencrypted binary packets.
 */
public data class BinaryBlob(
    public val header: BinaryHeader,
    public val stream: BinaryStream,
) : AutoCloseable {
    @Volatile
    private var pendingAppend: PendingBinaryAppend? = null

    /**
     * Appends the captured bytes to [BinaryHeader.path], retrying any pending batch first.
     * @return true if the stream was flushed, or false if a packet group is still being written.
     */
    @Synchronized
    public fun appendToFile(retryCount: Int): Boolean {
        pendingAppend?.let { append(it, retryCount) }
        val bytes = stream.incrementalSnapshotOrNull() ?: return false
        append(PendingBinaryAppend(bytes), retryCount)
        return true
    }

    private fun append(
        batch: PendingBinaryAppend,
        retryCount: Int,
    ) {
        pendingAppend = batch
        batch.writeTo(header.path, retryCount)
        pendingAppend = null
    }

    /**
     * @return the number of bytes waiting to be written.
     */
    public fun readableBytes(): Int {
        return stream.readableBytes() + (pendingAppend?.size ?: 0)
    }

    override fun close() {
        stream.close()
        pendingAppend = null
    }
}
