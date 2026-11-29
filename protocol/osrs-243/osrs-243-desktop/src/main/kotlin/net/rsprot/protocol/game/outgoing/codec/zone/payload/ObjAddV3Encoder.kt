package net.rsprot.protocol.game.outgoing.codec.zone.payload

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.game.outgoing.zone.payload.ObjAddV3
import net.rsprot.protocol.internal.game.outgoing.codec.zone.payload.ZoneProtEncoder

public class ObjAddV3Encoder : ZoneProtEncoder<ObjAddV3> {
    override val prot: ServerProt = GameServerProt.OBJ_ADD_V3

    override fun encode(
        buffer: JagByteBuf,
        message: ObjAddV3,
    ) {
        buffer.p2Alt2(message.id)
        buffer.p2Alt3(message.timeUntilPublic)
        buffer.p4Alt1(message.quantity)
        buffer.p1Alt3(message.coordInZonePacked)
        buffer.p2(message.timeUntilDespawn)
        buffer.p1Alt3(message.opFlags.toInt())
        buffer.p1Alt1(message.ownershipType)
        buffer.p1Alt2(if (message.neverBecomesPublic) 1 else 0)
    }
}
