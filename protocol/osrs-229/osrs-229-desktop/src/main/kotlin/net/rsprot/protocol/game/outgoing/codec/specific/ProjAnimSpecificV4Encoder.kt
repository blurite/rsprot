package net.rsprot.protocol.game.outgoing.codec.specific

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.game.outgoing.specific.ProjAnimSpecificV4
import net.rsprot.protocol.message.codec.MessageEncoder

public class ProjAnimSpecificV4Encoder : MessageEncoder<ProjAnimSpecificV4> {
    override val prot: ServerProt = GameServerProt.PROJANIM_SPECIFIC_V4

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: ProjAnimSpecificV4,
    ) {
        buffer.p1Alt2(message.startHeight)
        buffer.p3Alt2(message.coordInBuildAreaPacked)
        buffer.p3Alt3(message.targetIndex)
        buffer.p2Alt3(message.endTime)
        buffer.p1(message.deltaZ)
        buffer.p1Alt2(message.endHeight)
        buffer.p2Alt2(message.id)
        buffer.p3Alt3(message.sourceIndex)
        buffer.p2Alt1(message.progress)
        buffer.p2Alt2(message.startTime)
        buffer.p1Alt2(message.deltaX)
        buffer.p1(message.angle)
    }
}
