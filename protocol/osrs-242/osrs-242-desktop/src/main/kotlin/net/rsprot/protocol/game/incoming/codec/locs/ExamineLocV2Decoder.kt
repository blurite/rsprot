package net.rsprot.protocol.game.incoming.codec.locs

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.locs.ExamineLocV2
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder

public class ExamineLocV2Decoder : MessageDecoder<ExamineLocV2> {
    override val prot: ClientProt = GameClientProt.EXAMINE_LOC_V2

    override fun decode(buffer: JagByteBuf): ExamineLocV2 {
        val id = buffer.g3Alt2()
        return ExamineLocV2(id)
    }
}
