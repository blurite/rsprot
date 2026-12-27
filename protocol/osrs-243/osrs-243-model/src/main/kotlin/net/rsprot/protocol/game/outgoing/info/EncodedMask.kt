package net.rsprot.protocol.game.outgoing.info

/** Single-tick immutable copy shared after filtering and observer tracking. */
internal class EncodedMask(
    val writer: ExtendedInfoWriterSupport<*>,
    val flag: Int,
    val data: ByteArray,
)
