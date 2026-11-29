package net.rsprot.protocol.game.outgoing.codec.map

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.codec.map.util.encodeRegion
import net.rsprot.protocol.game.outgoing.map.RebuildRegionV1
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.message.codec.MessageEncoder

public class RebuildRegionV1Encoder : MessageEncoder<RebuildRegionV1> {
    override val prot: ServerProt = GameServerProt.REBUILD_REGION_V1

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: RebuildRegionV1,
    ) {
        buffer.p2Alt1(message.zoneX)
        buffer.p2Alt2(message.zoneZ)
        buffer.p1Alt3(if (message.reload) 1 else 0)

        encodeRegion(buffer, message.zones)
    }
}
