package net.rsprot.protocol.game.outgoing.codec.zone.payload

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.game.outgoing.zone.payload.SoundAreaV2
import net.rsprot.protocol.internal.game.outgoing.codec.zone.payload.ZoneProtEncoder

public class SoundAreaV2Encoder : ZoneProtEncoder<SoundAreaV2> {
    override val prot: ServerProt = GameServerProt.SOUND_AREA_V2

    override fun encode(
        buffer: JagByteBuf,
        message: SoundAreaV2,
    ) {
        buffer.p1Alt1(message.range)
        buffer.p1(message.coordInZonePacked)
        buffer.p1Alt1(message.loops)
        buffer.p1Alt3(message.dropOffRange)
        buffer.p1Alt3(message.delay)
        buffer.p2Alt1(message.id)
    }
}
