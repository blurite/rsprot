package net.rsprot.protocol.game.outgoing.codec.map

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.codec.map.util.encodeRegion
import net.rsprot.protocol.game.outgoing.map.RebuildWorldEntityV1
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.message.codec.MessageEncoder
import net.rsprot.protocol.metadata.Consistent

@Consistent
public class RebuildWorldEntityV1Encoder : MessageEncoder<RebuildWorldEntityV1> {
    override val prot: ServerProt = GameServerProt.REBUILD_WORLDENTITY_V1

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: RebuildWorldEntityV1,
    ) {
        buffer.p2(message.index)
        buffer.p2(message.baseX)
        buffer.p2(message.baseZ)
        try {
            buffer.buffer.writeBytes(
                message.gpiInitBlock,
                message.gpiInitBlock.readerIndex(),
                message.gpiInitBlock.readableBytes(),
            )
        } finally {
            message.gpiInitBlock.release()
        }

        encodeRegion(buffer, message.zones)
    }
}
