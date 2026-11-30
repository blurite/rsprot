package net.rsprot.protocol.game.outgoing.codec.friendchat

import net.rsprot.buffer.JagByteBuf
import net.rsprot.crypto.cipher.StreamCipher
import net.rsprot.protocol.ServerProt
import net.rsprot.protocol.game.outgoing.friendchat.UpdateFriendChatChannelFull
import net.rsprot.protocol.game.outgoing.prot.GameServerProt
import net.rsprot.protocol.message.codec.MessageEncoder
import net.rsprot.protocol.metadata.Consistent

@Consistent
public class UpdateFriendChatChannelFullEncoder : MessageEncoder<UpdateFriendChatChannelFull> {
    override val prot: ServerProt = GameServerProt.UPDATE_FRIENDCHAT_CHANNEL_FULL

    override fun encode(
        streamCipher: StreamCipher,
        buffer: JagByteBuf,
        message: UpdateFriendChatChannelFull,
    ) {
        when (val update = message.updateType) {
            is UpdateFriendChatChannelFull.JoinUpdate -> {
                buffer.pjstr(update.channelOwner)
                buffer.p8(update.channelNameBase37)
                buffer.p1(update.kickRank)
                if (update.entries.isEmpty()) {
                    buffer.p1(0xFF)
                } else {
                    buffer.p1(update.entries.size)
                    for (entry in update.entries) {
                        buffer.pjstr(entry.name)
                        buffer.p2(entry.worldId)
                        buffer.p1(entry.rank)
                        buffer.pjstr(entry.worldName)
                    }
                }
            }
            UpdateFriendChatChannelFull.LeaveUpdate -> {
                // No-op, no updates
            }
        }
    }
}
