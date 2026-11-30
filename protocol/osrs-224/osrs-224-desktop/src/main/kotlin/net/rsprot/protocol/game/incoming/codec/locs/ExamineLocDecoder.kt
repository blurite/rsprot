package net.rsprot.protocol.game.incoming.codec.locs

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.locs.ExamineLoc
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder

public class ExamineLocDecoder : MessageDecoder<ExamineLoc> {
    override val prot: ClientProt = GameClientProt.EXAMINE_LOC

    override fun decode(buffer: JagByteBuf): ExamineLoc {
        val id = buffer.g2Alt2()
        return ExamineLoc(id)
    }
}
