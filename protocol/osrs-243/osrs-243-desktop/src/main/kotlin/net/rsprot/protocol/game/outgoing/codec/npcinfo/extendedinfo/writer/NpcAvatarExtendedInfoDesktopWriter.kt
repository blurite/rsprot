@file:Suppress("DuplicatedCode")

package net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.writer

import com.github.michaelbull.logging.InlineLogger
import net.rsprot.buffer.JagByteBuf
import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcBaseAnimationSetEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcBodyCustomisationEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcCombatLevelChangeEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcExactMoveEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcFaceEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcFreezeEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcHeadCustomisationEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcHeadIconCustomisationEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcHeadbarEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcHitmarkEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcNameChangeEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcSayEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcSequenceEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcSpotAnimEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcTintingEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcTransformationEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcTransparencyEncoder
import net.rsprot.protocol.game.outgoing.codec.npcinfo.extendedinfo.NpcVisibleOpsEncoder
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatarExtendedInfo
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatarExtendedInfoBlocks
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcAvatarExtendedInfoWriter
import net.rsprot.protocol.internal.game.outgoing.info.ExtendedInfo
import net.rsprot.protocol.internal.game.outgoing.info.encoder.OnDemandExtendedInfoEncoder
import net.rsprot.protocol.internal.game.outgoing.info.encoder.PrecomputedExtendedInfoEncoder
import net.rsprot.protocol.internal.game.outgoing.info.npcinfo.encoder.NpcExtendedInfoEncoders

@Suppress("DuplicatedCode")
public class NpcAvatarExtendedInfoDesktopWriter :
    NpcAvatarExtendedInfoWriter(
        OldSchoolClientType.DESKTOP,
        NpcExtendedInfoEncoders(
            OldSchoolClientType.DESKTOP,
            NpcSpotAnimEncoder(),
            NpcSayEncoder(),
            NpcVisibleOpsEncoder(),
            NpcExactMoveEncoder(),
            NpcSequenceEncoder(),
            NpcTintingEncoder(),
            NpcHeadIconCustomisationEncoder(),
            NpcNameChangeEncoder(),
            NpcHeadCustomisationEncoder(),
            NpcBodyCustomisationEncoder(),
            NpcTransformationEncoder(),
            NpcCombatLevelChangeEncoder(),
            NpcHitmarkEncoder(),
            NpcHeadbarEncoder(),
            NpcFaceEncoder(),
            NpcBaseAnimationSetEncoder(),
            NpcTransparencyEncoder(),
            NpcFreezeEncoder(),
        ),
    ) {
    private fun convertFlags(constantFlags: Int): Int {
        var clientFlags = 0
        if (constantFlags and NpcAvatarExtendedInfo.TINTING != 0) {
            clientFlags = clientFlags or TINTING
        }
        if (constantFlags and NpcAvatarExtendedInfo.SAY != 0) {
            clientFlags = clientFlags or SAY
        }
        if (constantFlags and NpcAvatarExtendedInfo.HITMARKS != 0) {
            clientFlags = clientFlags or HITMARKS
        }
        if (constantFlags and NpcAvatarExtendedInfo.HEADBARS != 0) {
            clientFlags = clientFlags or HEADBARS
        }
        if (constantFlags and NpcAvatarExtendedInfo.SEQUENCE != 0) {
            clientFlags = clientFlags or SEQUENCE
        }
        if (constantFlags and NpcAvatarExtendedInfo.EXACT_MOVE != 0) {
            clientFlags = clientFlags or EXACT_MOVE
        }
        if (constantFlags and NpcAvatarExtendedInfo.SPOTANIM != 0) {
            clientFlags = clientFlags or SPOTANIM
        }
        if (constantFlags and NpcAvatarExtendedInfo.TRANSFORMATION != 0) {
            clientFlags = clientFlags or TRANSFORMATION
        }
        if (constantFlags and NpcAvatarExtendedInfo.BODY_CUSTOMISATION != 0) {
            clientFlags = clientFlags or BODY_CUSTOMISATION
        }
        if (constantFlags and NpcAvatarExtendedInfo.HEAD_CUSTOMISATION != 0) {
            clientFlags = clientFlags or HEAD_CUSTOMISATION
        }
        if (constantFlags and NpcAvatarExtendedInfo.LEVEL_CHANGE != 0) {
            clientFlags = clientFlags or LEVEL_CHANGE
        }
        if (constantFlags and NpcAvatarExtendedInfo.OPS != 0) {
            clientFlags = clientFlags or OPS
        }
        if (constantFlags and NpcAvatarExtendedInfo.NAME_CHANGE != 0) {
            clientFlags = clientFlags or NAME_CHANGE
        }
        if (constantFlags and NpcAvatarExtendedInfo.HEADICON_CUSTOMISATION != 0) {
            clientFlags = clientFlags or HEADICON_CUSTOMISATION
        }
        if (constantFlags and NpcAvatarExtendedInfo.BAS_CHANGE != 0) {
            clientFlags = clientFlags or BAS_CHANGE
        }
        if (constantFlags and NpcAvatarExtendedInfo.FACE != 0) {
            clientFlags = clientFlags or FACING
        }
        if (constantFlags and NpcAvatarExtendedInfo.TRANSPARENCY != 0) {
            clientFlags = clientFlags or TRANSPARENCY
        }
        if (constantFlags and NpcAvatarExtendedInfo.FREEZE != 0) {
            clientFlags = clientFlags or FREEZE
        }
        return clientFlags
    }

    override val residentDesktop: Boolean = true

    override fun supportsTemplate(flag: Int): Boolean = flag and SHAREABLE.inv() == 0

    override fun pExtendedInfo(
        buffer: JagByteBuf,
        localIndex: Int,
        observerIndex: Int,
        flag: Int,
        blocks: NpcAvatarExtendedInfoBlocks,
    ) {
        // Only explicitly reviewed precomputed blocks are shareable. New blocks,
        // hits, head bars and observer-specific tints use the ordinary writer.
        val reusable = flag and SHAREABLE.inv() == 0
        if (reusable && reuseMask(blocks, buffer, flag)) return
        var clientFlag = convertFlags(flag)
        if (clientFlag and 0xFF.inv() != 0) clientFlag = clientFlag or EXTENDED_SHORT
        if (clientFlag and 0xFFFF.inv() != 0) clientFlag = clientFlag or EXTENDED_MEDIUM
        if (clientFlag and 0xFFFFFF.inv() != 0) clientFlag = clientFlag or EXTENDED_INT
        var outFlag = clientFlag and (EXTENDED_SHORT or EXTENDED_MEDIUM or EXTENDED_INT)
        val flagIndex = buffer.writerIndex()

        buffer.p1(clientFlag)
        if (clientFlag and EXTENDED_SHORT != 0) {
            buffer.p1(clientFlag shr 8)
        }
        if (clientFlag and EXTENDED_MEDIUM != 0) {
            buffer.p1(clientFlag shr 16)
        }
        if (clientFlag and EXTENDED_INT != 0) {
            buffer.p1(clientFlag shr 24)
        }

        outFlag = outFlag or pCached(buffer, clientFlag, HEAD_CUSTOMISATION, blocks.headCustomisation)
        outFlag = outFlag or pCached(buffer, clientFlag, OPS, blocks.visibleOps)
        outFlag = outFlag or pCached(buffer, clientFlag, FREEZE, blocks.freeze)
        outFlag = outFlag or pCached(buffer, clientFlag, SAY, blocks.say)
        outFlag = outFlag or pCached(buffer, clientFlag, SPOTANIM, blocks.spotAnims)
        outFlag = outFlag or pCached(buffer, clientFlag, TRANSFORMATION, blocks.transformation)
        outFlag = outFlag or pCached(buffer, clientFlag, EXACT_MOVE, blocks.exactMove)
        outFlag = outFlag or pCached(buffer, clientFlag, BAS_CHANGE, blocks.baseAnimationSet)
        outFlag = outFlag or pCached(buffer, clientFlag, FACING, blocks.face)
        outFlag = outFlag or pCached(buffer, clientFlag, SEQUENCE, blocks.sequence)
        outFlag = outFlag or pCached(buffer, clientFlag, BODY_CUSTOMISATION, blocks.bodyCustomisation)
        outFlag = outFlag or pCached(buffer, clientFlag, TRANSPARENCY, blocks.transparency)
        outFlag = outFlag or pOnDemand(buffer, clientFlag, HITMARKS, blocks.hitmarkList, localIndex, observerIndex)
        outFlag = outFlag or pCached(buffer, clientFlag, HEADICON_CUSTOMISATION, blocks.headIconCustomisation)
        outFlag = outFlag or pOnDemand(buffer, clientFlag, HEADBARS, blocks.headbarList, localIndex, observerIndex)
        outFlag = outFlag or pCached(buffer, clientFlag, LEVEL_CHANGE, blocks.combatLevelChange)
        outFlag = outFlag or pCached(buffer, clientFlag, NAME_CHANGE, blocks.nameChange)
        outFlag = outFlag or pCached(buffer, clientFlag, TINTING, blocks.tinting)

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
            if (outFlag and EXTENDED_INT != 0) {
                buffer.p1(outFlag shr 24)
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

    @Suppress("SameParameterValue")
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
            NpcAvatarExtendedInfo.SAY or
                NpcAvatarExtendedInfo.SEQUENCE or
                NpcAvatarExtendedInfo.SPOTANIM or
                NpcAvatarExtendedInfo.FACE or
                NpcAvatarExtendedInfo.EXACT_MOVE or
                NpcAvatarExtendedInfo.FREEZE or
                NpcAvatarExtendedInfo.TRANSPARENCY

        private val logger = InlineLogger()
        private const val EXTENDED_SHORT: Int = 0x4
        private const val EXTENDED_MEDIUM: Int = 0x2000
        private const val EXTENDED_INT: Int = 0x200000

        private const val LEVEL_CHANGE: Int = 0x200
        private const val SEQUENCE: Int = 0x2
        private const val NAME_CHANGE: Int = 0x8000
        private const val OPS: Int = 0x800
        private const val SPOTANIM: Int = 0x10
        private const val HEADBARS: Int = 0x1000000
        private const val BAS_CHANGE: Int = 0x100000
        private const val SAY: Int = 0x80
        private const val EXACT_MOVE: Int = 0x400
        private const val HITMARKS: Int = 0x10000
        private const val TRANSFORMATION: Int = 0x1
        private const val FACING: Int = 0x8
        private const val HEADICON_CUSTOMISATION: Int = 0x20000
        private const val BODY_CUSTOMISATION: Int = 0x4000
        private const val HEAD_CUSTOMISATION: Int = 0x80000
        private const val TINTING: Int = 0x1000
        private const val TRANSPARENCY: Int = 0x100
        private const val FREEZE: Int = 0x20

        private const val BODY_CUSTOMISATION_V2: Int = 0x800000
    }
}
