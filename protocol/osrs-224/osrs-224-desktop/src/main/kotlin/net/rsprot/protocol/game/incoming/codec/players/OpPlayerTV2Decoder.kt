package net.rsprot.protocol.game.incoming.codec.players

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.players.OpPlayerTV2
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder
import net.rsprot.protocol.util.gCombinedId

public class OpPlayerTV2Decoder : MessageDecoder<OpPlayerTV2> {
    override val prot: ClientProt = GameClientProt.OPPLAYERT_V2

    override fun decode(buffer: JagByteBuf): OpPlayerTV2 {
        val index = buffer.g2Alt3()
        val selectedSub = buffer.g2()
        val selectedObj = buffer.g2Alt1()
        val combinedId = buffer.gCombinedId()
        val controlKey = buffer.g1() == 1
        return OpPlayerTV2(
            index,
            controlKey,
            combinedId,
            selectedSub,
            selectedObj,
        )
    }
}
