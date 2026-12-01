package net.rsprot.protocol.game.incoming.codec.objs

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.objs.OpObjTV2
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder
import net.rsprot.protocol.util.gCombinedIdAlt1

public class OpObjTV2Decoder : MessageDecoder<OpObjTV2> {
    override val prot: ClientProt = GameClientProt.OPOBJT_V2

    override fun decode(buffer: JagByteBuf): OpObjTV2 {
        val z = buffer.g2()
        val selectedObj = buffer.g2Alt1()
        val selectedSub = buffer.g2Alt3()
        val id = buffer.g2Alt3()
        val x = buffer.g2Alt1()
        val selectedCombinedId = buffer.gCombinedIdAlt1()
        val controlKey = buffer.g1() == 1
        return OpObjTV2(
            id,
            x,
            z,
            controlKey,
            selectedCombinedId,
            selectedSub,
            selectedObj,
        )
    }
}
