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
        // The function at the bottom of the OBJ_ADD_V3 has a consistent order,
        // making it easy to identify all the properties of this packet:
        // obj_add(level, x, z, id, quantity, opFlags,
        // timeUntilPublic, timeUntilDespawn, ownershipType, neverBecomesPublic)
        buffer.p1(if (message.neverBecomesPublic) 1 else 0)
        buffer.p1Alt2(message.ownershipType)
        buffer.p1Alt1(message.coordInZonePacked)
        buffer.p2Alt1(message.timeUntilDespawn)
        buffer.p1Alt2(message.opFlags.toInt())
        buffer.p2Alt2(message.id)
        buffer.p2Alt1(message.timeUntilPublic)
        buffer.p4Alt1(message.quantity)
    }
}
