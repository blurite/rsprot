package net.rsprot.protocol.game.incoming.codec.players

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.players.OpPlayerTV2
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder
import net.rsprot.protocol.util.gCombinedIdAlt3

public class OpPlayerTV2Decoder : MessageDecoder<OpPlayerTV2> {
    override val prot: ClientProt = GameClientProt.OPPLAYERT_V2

    override fun decode(buffer: JagByteBuf): OpPlayerTV2 {
        val index = buffer.g2Alt2()
        val selectedSub = buffer.g2Alt1()
        val selectedCombinedId = buffer.gCombinedIdAlt3()
        val controlKey = buffer.g1Alt3() == 1
        val selectedObj = buffer.g2Alt3()
        return OpPlayerTV2(
            index,
            controlKey,
            selectedCombinedId,
            selectedSub,
            selectedObj,
        )
    }
}
