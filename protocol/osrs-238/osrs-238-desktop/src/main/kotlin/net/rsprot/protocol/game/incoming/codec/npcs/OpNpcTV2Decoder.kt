package net.rsprot.protocol.game.incoming.codec.npcs

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.npcs.OpNpcTV2
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder
import net.rsprot.protocol.util.gCombinedIdAlt1

public class OpNpcTV2Decoder : MessageDecoder<OpNpcTV2> {
    override val prot: ClientProt = GameClientProt.OPNPCT_V2

    override fun decode(buffer: JagByteBuf): OpNpcTV2 {
        val index = buffer.g2Alt3()
        val selectedObj = buffer.g2Alt2()
        val selectedCombinedId = buffer.gCombinedIdAlt1()
        val controlKey = buffer.g1Alt2() == 1
        val selectedSub = buffer.g2Alt3()
        return OpNpcTV2(
            index,
            controlKey,
            selectedCombinedId,
            selectedSub,
            selectedObj,
        )
    }
}
