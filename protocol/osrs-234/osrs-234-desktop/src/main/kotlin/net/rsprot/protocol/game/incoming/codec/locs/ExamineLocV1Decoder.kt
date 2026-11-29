package net.rsprot.protocol.game.incoming.codec.locs

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.locs.ExamineLocV1
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder

public class ExamineLocV1Decoder : MessageDecoder<ExamineLocV1> {
    override val prot: ClientProt = GameClientProt.EXAMINE_LOC_V1

    override fun decode(buffer: JagByteBuf): ExamineLocV1 {
        val id = buffer.g2Alt1()
        return ExamineLocV1(id)
    }
}
