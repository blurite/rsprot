package net.rsprot.protocol.game.incoming.codec.npcs

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.npcs.OpNpcTV2
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder
import net.rsprot.protocol.util.gCombinedIdAlt3

public class OpNpcTV2Decoder : MessageDecoder<OpNpcTV2> {
    override val prot: ClientProt = GameClientProt.OPNPCT_V2

    override fun decode(buffer: JagByteBuf): OpNpcTV2 {
        val selectedObj = buffer.g2Alt3()
        val selectedCombinedId = buffer.gCombinedIdAlt3()
        val selectedSub = buffer.g2Alt1()
        val controlKey = buffer.g1Alt3() == 1
        val index = buffer.g2Alt3()
        return OpNpcTV2(
            index,
            controlKey,
            selectedCombinedId,
            selectedSub,
            selectedObj,
        )
    }
}
