package net.rsprot.protocol.game.outgoing.codec.specific

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.game.outgoing.specific.ProjAnimSpecificV5
import net.rsprot.protocol.message.codec.MessageEncoder

public class ProjAnimSpecificV5Encoder : MessageEncoder<ProjAnimSpecificV5> {
    override val prot: ServerProt = GameServerProt.PROJANIM_SPECIFIC_V5

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: ProjAnimSpecificV5,
    ) {
        buffer.p4Alt1(message.start.packed)
        buffer.p2Alt2(message.startHeight)
        buffer.p2(message.endHeight)
        buffer.p2Alt3(message.id)
        buffer.p4Alt2(message.end.packed)
        buffer.p1Alt2(message.angle)
        buffer.p2Alt2(message.startTime)
        buffer.p3Alt2(message.sourceIndex)
        buffer.p3Alt3(message.targetIndex)
        buffer.p2(message.progress)
        buffer.p2Alt3(message.endTime)
    }
}
