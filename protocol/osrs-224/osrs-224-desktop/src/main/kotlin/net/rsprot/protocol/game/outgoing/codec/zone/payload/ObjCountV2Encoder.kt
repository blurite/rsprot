package net.rsprot.protocol.game.outgoing.codec.zone.payload

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.game.outgoing.zone.payload.ObjCountV2
import net.rsprot.protocol.internal.game.outgoing.codec.zone.payload.ZoneProtEncoder

public class ObjCountV2Encoder : ZoneProtEncoder<ObjCountV2> {
    override val prot: ServerProt = GameServerProt.OBJ_COUNT_V2

    override fun encode(
        buffer: JagByteBuf,
        message: ObjCountV2,
    ) {
        // The function at the bottom of the OBJ_COUNT_V2 has a consistent order,
        // making it easy to identify all the properties of this packet:
        // obj_count(level, x, z, id, oldQuantity, newQuantity)
        buffer.p4Alt2(message.oldQuantity)
        buffer.p2Alt2(message.id)
        buffer.p4Alt1(message.newQuantity)
        buffer.p1Alt2(message.coordInZonePacked)
    }
}
