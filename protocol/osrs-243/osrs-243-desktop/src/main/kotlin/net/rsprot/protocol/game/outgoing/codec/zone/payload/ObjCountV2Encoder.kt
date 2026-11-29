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
        buffer.p4Alt2(message.newQuantity)
        buffer.p2Alt2(message.id)
        buffer.p1Alt1(message.coordInZonePacked)
        buffer.p4Alt1(message.oldQuantity)
    }
}
