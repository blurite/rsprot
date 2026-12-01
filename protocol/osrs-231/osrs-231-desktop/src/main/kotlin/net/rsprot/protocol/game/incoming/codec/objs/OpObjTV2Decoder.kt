package net.rsprot.protocol.game.incoming.codec.objs

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.objs.OpObjTV2
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder
import net.rsprot.protocol.util.gCombinedId

public class OpObjTV2Decoder : MessageDecoder<OpObjTV2> {
    override val prot: ClientProt = GameClientProt.OPOBJT_V2

    override fun decode(buffer: JagByteBuf): OpObjTV2 {
        val x = buffer.g2Alt2()
        val selectedObj = buffer.g2Alt3()
        val id = buffer.g2Alt1()
        val selectedCombinedId = buffer.gCombinedId()
        val selectedSub = buffer.g2Alt2()
        val z = buffer.g2Alt1()
        val controlKey = buffer.g1Alt1() == 1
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
