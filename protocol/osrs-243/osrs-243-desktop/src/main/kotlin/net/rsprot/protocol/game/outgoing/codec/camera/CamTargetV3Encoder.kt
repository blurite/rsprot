package net.rsprot.protocol.game.outgoing.codec.camera

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.camera.CamTargetV3
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.message.codec.MessageEncoder

public class CamTargetV3Encoder : MessageEncoder<CamTargetV3> {
    override val prot: ServerProt = GameServerProt.CAM_TARGET_V3

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: CamTargetV3,
    ) {
        when (val type = message.type) {
            is CamTargetV3.PlayerCamTarget -> {
                buffer.p1Alt2(0)
                buffer.p4Alt1(type.index)
            }
            is CamTargetV3.NpcCamTarget -> {
                buffer.p1Alt2(1)
                buffer.p4Alt1(type.index)
            }
            is CamTargetV3.WorldEntityTarget -> {
                buffer.p1Alt2(2)
                buffer.p4Alt1(type.index)
            }
            is CamTargetV3.CoordGridTarget -> {
                buffer.p1Alt2(3)
                buffer.p4Alt1(type.coordGrid.packed)
            }
        }
    }
}
