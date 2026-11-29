package net.rsprot.protocol.game.incoming.codec.locs

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.locs.OpLocV1
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder

public class OpLoc1V1Decoder : MessageDecoder<OpLocV1> {
    override val prot: ClientProt = GameClientProt.OPLOC1_V1

    override fun decode(buffer: JagByteBuf): OpLocV1 {
        val x = buffer.g2Alt1()
        val controlKey = buffer.g1Alt2() == 1
        val z = buffer.g2Alt2()
        val id = buffer.g2Alt2()
        return OpLocV1(
            id,
            x,
            z,
            controlKey,
            1,
        )
    }
}
