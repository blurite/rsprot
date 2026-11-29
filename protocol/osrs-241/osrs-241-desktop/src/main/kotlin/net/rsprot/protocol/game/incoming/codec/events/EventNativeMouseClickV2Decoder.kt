package net.rsprot.protocol.game.incoming.codec.events

import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.ClientProt
import net.rsprot.protocol.game.incoming.events.EventNativeMouseClickV2
import net.rsprot.protocol.game.incoming.prot.GameClientProt
import net.rsprot.protocol.message.codec.MessageDecoder

public class EventNativeMouseClickV2Decoder : MessageDecoder<EventNativeMouseClickV2> {
    override val prot: ClientProt = GameClientProt.EVENT_NATIVE_MOUSE_CLICK_V2

    override fun decode(buffer: JagByteBuf): EventNativeMouseClickV2 {
        val y = buffer.g2Alt3()
        val x = buffer.g2Alt3()
        val packed = buffer.g2Alt2()
        val code = buffer.g1Alt2()
        val rightClick = packed and 0x1 != 0
        val lastTransmittedMouseClick = packed ushr 1
        return EventNativeMouseClickV2(
            lastTransmittedMouseClick,
            code,
            rightClick,
            x,
            y,
        )
    }
}
