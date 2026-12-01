package net.rsprot.protocol.game.incoming.codec.objs

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.objs.ExamineObjV2
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder

public class ExamineObjV2Decoder : MessageDecoder<ExamineObjV2> {
    override val prot: ClientProt = GameClientProt.EXAMINE_OBJ_V2

    override fun decode(buffer: JagByteBuf): ExamineObjV2 {
        val x = buffer.g2Alt3()
        val z = buffer.g2Alt3()
        val id = buffer.g2Alt3()
        return ExamineObjV2(
            id,
            x,
            z,
        )
    }
}
