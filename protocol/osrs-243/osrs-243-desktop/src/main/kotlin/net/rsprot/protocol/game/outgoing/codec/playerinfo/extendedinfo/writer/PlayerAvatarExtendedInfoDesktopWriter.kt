@file:Suppress("DuplicatedCode")

package net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.writer

import com.github.michaelbull.logging.InlineLogger
import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerAppearanceEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerChatEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerExactMoveEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerFacingEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerFreezeEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerHeadbarEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerHitEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerMoveSpeedEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerResetEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerSayEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerSequenceEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerSpotAnimEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerTemporaryMoveSpeedEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerTintingEncoder
import net.rsprot.protocol.game.outgoing.codec.playerinfo.extendedinfo.PlayerTransparencyEncoder
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerAvatarExtendedInfo
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerAvatarExtendedInfoBlocks
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerAvatarExtendedInfoWriter
import net.rsprot.protocol.internal.game.outgoing.info.ExtendedInfo
import net.rsprot.protocol.internal.game.outgoing.info.encoder.OnDemandExtendedInfoEncoder
import net.rsprot.protocol.internal.game.outgoing.info.encoder.PrecomputedExtendedInfoEncoder
import net.rsprot.protocol.internal.game.outgoing.info.playerinfo.encoder.PlayerExtendedInfoEncoders

public class PlayerAvatarExtendedInfoDesktopWriter :
    PlayerAvatarExtendedInfoWriter(
        OldSchoolClientType.DESKTOP,
        PlayerExtendedInfoEncoders(
            OldSchoolClientType.DESKTOP,
            PlayerAppearanceEncoder(),
            PlayerChatEncoder(),
            PlayerExactMoveEncoder(),
            PlayerFacingEncoder(),
            PlayerHitEncoder(),
            PlayerHeadbarEncoder(),
            PlayerMoveSpeedEncoder(),
            PlayerSayEncoder(),
            PlayerSequenceEncoder(),
            PlayerSpotAnimEncoder(),
            PlayerTemporaryMoveSpeedEncoder(),
            PlayerTintingEncoder(),
            PlayerTransparencyEncoder(),
            PlayerFreezeEncoder(),
            PlayerResetEncoder(),
        ),
    ) {
    private fun convertFlags(constantFlags: Int): Int {
        var clientFlags = 0
        if (constantFlags and PlayerAvatarExtendedInfo.APPEARANCE != 0) {
            clientFlags = clientFlags or APPEARANCE
        }
        if (constantFlags and PlayerAvatarExtendedInfo.MOVE_SPEED != 0) {
            clientFlags = clientFlags or MOVE_SPEED
        }
        if (constantFlags and PlayerAvatarExtendedInfo.TINTING != 0) {
            clientFlags = clientFlags or TINTING
        }
        if (constantFlags and PlayerAvatarExtendedInfo.FACE != 0) {
            clientFlags = clientFlags or FACE
        }
        if (constantFlags and PlayerAvatarExtendedInfo.SAY != 0) {
            clientFlags = clientFlags or SAY
        }
        if (constantFlags and PlayerAvatarExtendedInfo.HITMARKS != 0) {
            clientFlags = clientFlags or HITMARKS
        }
        if (constantFlags and PlayerAvatarExtendedInfo.HEADBARS != 0) {
            clientFlags = clientFlags or HEADBARS
        }
        if (constantFlags and PlayerAvatarExtendedInfo.SEQUENCE != 0) {
            clientFlags = clientFlags or SEQUENCE
        }
        if (constantFlags and PlayerAvatarExtendedInfo.CHAT != 0) {
            clientFlags = clientFlags or CHAT
        }
        if (constantFlags and PlayerAvatarExtendedInfo.TEMP_MOVE_SPEED != 0) {
            clientFlags = clientFlags or TEMP_MOVE_SPEED
        }
        if (constantFlags and PlayerAvatarExtendedInfo.EXACT_MOVE != 0) {
            clientFlags = clientFlags or EXACT_MOVE
        }
        if (constantFlags and PlayerAvatarExtendedInfo.SPOTANIM != 0) {
            clientFlags = clientFlags or SPOTANIM
        }
        if (constantFlags and PlayerAvatarExtendedInfo.TRANSPARENCY != 0) {
            clientFlags = clientFlags or TRANSPARENCY
        }
        if (constantFlags and PlayerAvatarExtendedInfo.FREEZE != 0) {
            clientFlags = clientFlags or FREEZE
        }
        if (constantFlags and PlayerAvatarExtendedInfo.PLAYER_RESET != 0) {
            clientFlags = clientFlags or PLAYER_RESET
        }
        return clientFlags
    }

    override val residentDesktop: Boolean = true

    override fun supportsTemplate(flag: Int): Boolean =
        flag and (SHAREABLE or PlayerAvatarExtendedInfo.HITMARKS).inv() == 0

    override fun pExtendedInfo(
        buffer: JagByteBuf,
        localIndex: Int,
        observerIndex: Int,
        flag: Int,
        blocks: PlayerAvatarExtendedInfoBlocks,
    ) {
        // Only explicitly reviewed precomputed blocks are shareable. New blocks,
        // hits, head bars and observer-specific tints use the ordinary writer.
        val reusable = flag and SHAREABLE.inv() == 0
        if (reusable && reuseMask(blocks, buffer, flag)) return
        var clientFlag = convertFlags(flag)
        if (clientFlag and 0xFF.inv() != 0) clientFlag = clientFlag or EXTENDED_SHORT
        if (clientFlag and 0xFFFF.inv() != 0) clientFlag = clientFlag or EXTENDED_MEDIUM
        var outFlag = clientFlag and (EXTENDED_SHORT or EXTENDED_MEDIUM)
        val flagIndex = buffer.writerIndex()

        buffer.p1(clientFlag)
        if (clientFlag and EXTENDED_SHORT != 0) {
            buffer.p1(clientFlag shr 8)
        }
        if (clientFlag and EXTENDED_MEDIUM != 0) {
            buffer.p1(clientFlag shr 16)
        }

        outFlag = outFlag or pCached(buffer, clientFlag, SPOTANIM, blocks.spotAnims)
        outFlag = outFlag or pCached(buffer, clientFlag, APPEARANCE, blocks.appearance)
        outFlag = outFlag or pCached(buffer, clientFlag, FREEZE, blocks.freeze)
        outFlag = outFlag or pCached(buffer, clientFlag, SAY, blocks.say)
        outFlag = outFlag or pCached(buffer, clientFlag, CHAT, blocks.chat)
        outFlag = outFlag or pOnDemand(buffer, clientFlag, TINTING, blocks.tinting, localIndex, observerIndex)
        outFlag = outFlag or pCached(buffer, clientFlag, MOVE_SPEED, blocks.moveSpeed)
        outFlag = outFlag or pOnDemand(buffer, clientFlag, HEADBARS, blocks.headbarList, localIndex, observerIndex)
        outFlag = outFlag or pOnDemand(buffer, clientFlag, HITMARKS, blocks.hitmarkList, localIndex, observerIndex)
        outFlag = outFlag or pCached(buffer, clientFlag, PLAYER_RESET, blocks.playerReset)
        outFlag = outFlag or pCached(buffer, clientFlag, TEMP_MOVE_SPEED, blocks.temporaryMoveSpeed)
        outFlag = outFlag or pCached(buffer, clientFlag, EXACT_MOVE, blocks.exactMove)
        outFlag = outFlag or pCached(buffer, clientFlag, TRANSPARENCY, blocks.transparency)
        outFlag = outFlag or pCached(buffer, clientFlag, FACE, blocks.face)
        outFlag = outFlag or pCached(buffer, clientFlag, SEQUENCE, blocks.sequence)

        if (reusable && outFlag == clientFlag) {
            rememberMask(blocks, buffer, flag, flagIndex)
        }
        if (outFlag != clientFlag) {
            val finalPos = buffer.writerIndex()
            buffer.writerIndex(flagIndex)
            buffer.p1(outFlag)
            if (outFlag and EXTENDED_SHORT != 0) {
                buffer.p1(outFlag shr 8)
            }
            if (outFlag and EXTENDED_MEDIUM != 0) {
                buffer.p1(outFlag shr 16)
            }
            buffer.writerIndex(finalPos)
        }
    }

    private fun <T : ExtendedInfo<T, E>, E : PrecomputedExtendedInfoEncoder<T>> pCached(
        buffer: JagByteBuf,
        clientFlag: Int,
        blockFlag: Int,
        block: T,
    ): Int {
        if (clientFlag and blockFlag == 0) return 0
        val pos = buffer.writerIndex()
        return try {
            pCachedData(buffer, block)
            blockFlag
        } catch (e: Exception) {
            buffer.writerIndex(pos)
            logger.error(e) {
                "Unable to put cached mask data for $block"
            }
            0
        }
    }

    private fun <T : ExtendedInfo<T, E>, E : OnDemandExtendedInfoEncoder<T>> pOnDemand(
        buffer: JagByteBuf,
        clientFlag: Int,
        blockFlag: Int,
        block: T,
        localIndex: Int,
        observerIndex: Int,
    ): Int {
        if (clientFlag and blockFlag == 0) return 0
        val pos = buffer.writerIndex()
        return try {
            pOnDemandData(buffer, localIndex, block, observerIndex)
            blockFlag
        } catch (e: Exception) {
            buffer.writerIndex(pos)
            logger.error(e) {
                "Unable to put on demand mask data for $block"
            }
            0
        }
    }

    @Suppress("unused")
    private companion object {
        private const val SHAREABLE =
            PlayerAvatarExtendedInfo.SAY or
                PlayerAvatarExtendedInfo.SEQUENCE or
                PlayerAvatarExtendedInfo.SPOTANIM or
                PlayerAvatarExtendedInfo.FACE or
                PlayerAvatarExtendedInfo.EXACT_MOVE or
                PlayerAvatarExtendedInfo.FREEZE or
                PlayerAvatarExtendedInfo.TRANSPARENCY or
                PlayerAvatarExtendedInfo.APPEARANCE or
                PlayerAvatarExtendedInfo.MOVE_SPEED or
                PlayerAvatarExtendedInfo.TEMP_MOVE_SPEED or
                PlayerAvatarExtendedInfo.CHAT

        private val logger = InlineLogger()
        private const val EXTENDED_SHORT = 0x2
        private const val EXTENDED_MEDIUM = 0x400

        private const val SEQUENCE = 0x20
        private const val APPEARANCE = 0x1
        private const val FACE = 0x80
        private const val PLAYER_RESET = 0x10
        private const val SAY = 0x8
        private const val CHAT = 0x2000
        private const val MOVE_SPEED = 0x4000
        private const val TINTING = 0x200
        private const val EXACT_MOVE = 0x8000
        private const val TEMP_MOVE_SPEED = 0x1000
        private const val SPOTANIM = 0x40
        private const val HEADBARS = 0x20000
        private const val HITMARKS = 0x10000
        private const val FREEZE = 0x40000
        private const val TRANSPARENCY = 0x80000

        // Name extras are part of appearance nowadays, and thus will not be used on their own
        private const val NAME_EXTRAS = 0x100
        private const val SPOTANIM_OLD = 0x100000
        private const val CHAT_OLD = 0x4
    }
}
