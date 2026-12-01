package net.rsprot.protocol.game.outgoing.codec.camera

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.camera.CamMoveToArc
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.message.codec.MessageEncoder
import net.rsprot.protocol.metadata.Consistent

@Consistent
public class CamMoveToArcEncoder : MessageEncoder<CamMoveToArc> {
    override val prot: ServerProt = GameServerProt.CAM_MOVETO_ARC

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: CamMoveToArc,
    ) {
        buffer.p1(message.destinationXInBuildArea)
        buffer.p1(message.destinationZInBuildArea)
        buffer.p2(message.height)
        buffer.p1(message.centerXInBuildArea)
        buffer.p1(message.centerZInBuildArea)
        buffer.p2(message.duration)
        buffer.pboolean(!message.maintainFixedAltitude)
        buffer.p1(message.function.id)
    }
}
