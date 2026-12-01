package net.rsprot.protocol.game.incoming.codec.npcs

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.npcs.ExamineNpc
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder

public class ExamineNpcDecoder : MessageDecoder<ExamineNpc> {
    override val prot: ClientProt = GameClientProt.EXAMINE_NPC

    override fun decode(buffer: JagByteBuf): ExamineNpc {
        val id = buffer.g2Alt3()
        return ExamineNpc(id)
    }
}
