package net.rsprot.protocol.game.outgoing.codec.interfaces

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.interfaces.IfSetModelV1
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.message.codec.MessageEncoder

public class IfSetModelV1Encoder : MessageEncoder<IfSetModelV1> {
    override val prot: ServerProt = GameServerProt.IF_SETMODEL_V1

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: IfSetModelV1,
    ) {
        buffer.p4Alt2(message.combinedId.combinedId)
        buffer.p2Alt2(message.model)
    }
}
