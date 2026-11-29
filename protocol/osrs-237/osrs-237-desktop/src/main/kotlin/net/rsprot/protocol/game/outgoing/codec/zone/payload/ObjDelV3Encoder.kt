package net.rsprot.protocol.game.outgoing.codec.zone.payload

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.game.outgoing.zone.payload.ObjDelV3
import net.rsprot.protocol.internal.game.outgoing.codec.zone.payload.ZoneProtEncoder

public class ObjDelV3Encoder : ZoneProtEncoder<ObjDelV3> {
    override val prot: ServerProt = GameServerProt.OBJ_DEL_V3

    override fun encode(
        buffer: JagByteBuf,
        message: ObjDelV3,
    ) {
        // The function at the bottom of the OBJ_DEL_V3 has a consistent order,
        // making it easy to identify all the properties of this packet:
        // obj_del(level, x, z, id, quantity)
        buffer.p4Alt2(message.quantity)
        buffer.p2Alt1(message.id)
        buffer.p1Alt1(message.coordInZonePacked)
    }
}
