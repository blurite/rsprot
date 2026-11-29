package net.rsprot.protocol.game.outgoing.codec.interfaces

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.interfaces.IfSetEventsV1
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.message.codec.MessageEncoder

public class IfSetEventsV1Encoder : MessageEncoder<IfSetEventsV1> {
    override val prot: ServerProt = GameServerProt.IF_SETEVENTS_V1

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: IfSetEventsV1,
    ) {
        buffer.p2(message.end)
        buffer.p2Alt3(message.start)
        buffer.p4Alt3(message.combinedId.combinedId)
        buffer.p4Alt2(message.events)
    }
}
