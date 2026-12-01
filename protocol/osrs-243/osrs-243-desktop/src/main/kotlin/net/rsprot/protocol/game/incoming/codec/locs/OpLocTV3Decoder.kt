package net.rsprot.protocol.game.incoming.codec.locs

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.locs.OpLocTV3
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder
import net.rsprot.protocol.util.gCombinedIdAlt1

public class OpLocTV3Decoder : MessageDecoder<OpLocTV3> {
    override val prot: ClientProt = GameClientProt.OPLOCT_V3

    override fun decode(buffer: JagByteBuf): OpLocTV3 {
        val z = buffer.g2Alt1()
        val selectedCombinedId = buffer.gCombinedIdAlt1()
        val selectedObj = buffer.g2()
        val controlKey = buffer.g1Alt2() == 1
        val selectedSub = buffer.g2Alt3()
        val x = buffer.g2Alt1()
        val id = buffer.g3Alt2()
        return OpLocTV3(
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
