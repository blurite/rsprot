package net.rsprot.protocol.game.outgoing.codec.specific

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.game.outgoing.specific.PlayerSpotAnimSpecificV2
import net.rsprot.protocol.message.codec.MessageEncoder

public class PlayerSpotAnimSpecificV2Encoder : MessageEncoder<PlayerSpotAnimSpecificV2> {
    override val prot: ServerProt = GameServerProt.PLAYER_SPOTANIM_SPECIFIC_V2

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: PlayerSpotAnimSpecificV2,
    ) {
        buffer.p2Alt1(message.index)
        buffer.p1Alt2(message.slot)
        buffer.p4Alt1((message.height shl 16) or message.delay)
        buffer.p2Alt3(message.id)
    }
}
