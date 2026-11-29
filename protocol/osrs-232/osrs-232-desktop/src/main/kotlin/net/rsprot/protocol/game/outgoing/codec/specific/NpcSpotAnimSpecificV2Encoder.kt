package net.rsprot.protocol.game.outgoing.codec.specific

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.game.outgoing.specific.NpcSpotAnimSpecificV2
import net.rsprot.protocol.message.codec.MessageEncoder

public class NpcSpotAnimSpecificV2Encoder : MessageEncoder<NpcSpotAnimSpecificV2> {
    override val prot: ServerProt = GameServerProt.NPC_SPOTANIM_SPECIFIC_V2

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: NpcSpotAnimSpecificV2,
    ) {
        buffer.p1Alt3(message.slot)
        buffer.p2Alt1(message.id)
        buffer.p4Alt1((message.height shl 16) or message.delay)
        buffer.p2Alt2(message.index)
    }
}
