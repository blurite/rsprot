package net.rsprot.protocol.internal.game.outgoing.info.npcinfo.encoder

import net.rsprot.buffer.bitbuffer.BitBuf
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.internal.game.outgoing.info.CoordGrid
import net.rsprot.protocol.internal.game.outgoing.info.npcinfo.NpcAvatarDetails

public interface NpcResolutionChangeEncoder {
    /** Opt in only when the desktop revision 243 resident wire format matches. */
    public val residentDesktop: Boolean get() = false

    public val clientType: OldSchoolClientType

    public fun encode(
        bitBuffer: BitBuf,
        details: NpcAvatarDetails,
        extendedInfo: Boolean,
        localPlayerCoordGrid: CoordGrid,
        largeDistance: Boolean,
        cycleCount: Int,
    )
}
