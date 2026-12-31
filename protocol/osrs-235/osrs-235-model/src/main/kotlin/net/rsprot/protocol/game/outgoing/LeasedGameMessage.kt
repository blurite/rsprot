package net.rsprot.protocol.game.outgoing

import net.rsprot.protocol.message.OutgoingGameMessage

/**
 * A game message whose codec reads from a borrowed resource.
 *
 * The session can observe a failed write before or after the encoder handles it,
 * so [safeRelease] must be safe to call repeatedly and from different threads.
 */
public interface LeasedGameMessage : OutgoingGameMessage {
    override fun safeRelease()
}
