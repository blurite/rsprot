package net.rsprot.protocol.game.outgoing.codec.playerinfo

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerInfoV2Packet
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.message.codec.MessageEncoder

public class PlayerInfoV2Encoder : MessageEncoder<PlayerInfoV2Packet> {
    override val prot: ServerProt = GameServerProt.PLAYER_INFO_V2

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: PlayerInfoV2Packet,
    ) {
        // Due to message extending byte buf holder, it is automatically released by the pipeline
        buffer.buffer.writeBytes(message.content())
    }
}
