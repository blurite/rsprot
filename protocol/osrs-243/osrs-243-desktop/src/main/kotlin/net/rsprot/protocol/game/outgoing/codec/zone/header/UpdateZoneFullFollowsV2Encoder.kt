package net.rsprot.protocol.game.outgoing.codec.zone.header

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.game.outgoing.zone.header.UpdateZoneFullFollowsV2
import net.rsprot.protocol.message.codec.MessageEncoder

public class UpdateZoneFullFollowsV2Encoder : MessageEncoder<UpdateZoneFullFollowsV2> {
    override val prot: ServerProt = GameServerProt.UPDATE_ZONE_FULL_FOLLOWS_V2

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: UpdateZoneFullFollowsV2,
    ) {
        buffer.p1Alt2(message.zoneZ)
        buffer.p1Alt1(message.zoneX)
        buffer.p1Alt2(message.level)
    }
}
