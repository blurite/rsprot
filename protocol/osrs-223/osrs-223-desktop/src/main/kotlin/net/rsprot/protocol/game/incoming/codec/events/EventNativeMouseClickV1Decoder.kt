package net.rsprot.protocol.game.incoming.codec.events

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.events.EventNativeMouseClickV1
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder

public class EventNativeMouseClickV1Decoder : MessageDecoder<EventNativeMouseClickV1> {
    override val prot: ClientProt = GameClientProt.EVENT_NATIVE_MOUSE_CLICK_V1

    override fun decode(buffer: JagByteBuf): EventNativeMouseClickV1 {
        val packedCoord = buffer.g4Alt3()
        val code = buffer.g1Alt3()
        val lastTransmittedMouseClick = buffer.g2Alt3()
        return EventNativeMouseClickV1(
            lastTransmittedMouseClick,
            code,
            packedCoord and 0xFFFF,
            packedCoord ushr 16 and 0xFFFF,
        )
    }
}
