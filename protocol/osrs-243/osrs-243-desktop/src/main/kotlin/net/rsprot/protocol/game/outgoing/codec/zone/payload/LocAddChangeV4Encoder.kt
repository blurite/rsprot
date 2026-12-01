package net.rsprot.protocol.game.outgoing.codec.zone.payload

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.game.outgoing.zone.payload.LocAddChangeV4
import net.rsprot.protocol.internal.game.outgoing.codec.zone.payload.ZoneProtEncoder

public class LocAddChangeV4Encoder : ZoneProtEncoder<LocAddChangeV4> {
    override val prot: ServerProt = GameServerProt.LOC_ADD_CHANGE_V4

    override fun encode(
        buffer: JagByteBuf,
        message: LocAddChangeV4,
    ) {
        buffer.p1Alt1(message.locPropertiesPacked)
        buffer.p1Alt3(message.coordInZonePacked)
        val ops = message.ops
        val opCount = ops?.size ?: 0
        buffer.p1Alt2(opCount)
        if (!ops.isNullOrEmpty()) {
            for ((key, value) in ops) {
                buffer.p1Alt3(key.toInt() - 1)
                buffer.pjstr(value)
            }
        }
        buffer.p1Alt2(message.opFlags.toInt())
        buffer.p3(message.id)
    }
}
