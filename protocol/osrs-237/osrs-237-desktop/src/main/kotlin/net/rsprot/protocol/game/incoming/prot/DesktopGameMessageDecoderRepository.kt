package net.rsprot.protocol.game.incoming.prot

import net.rsprot.compression.provider.HuffmanCodecProvider
import net.rsprot.protocol.ProtRepository
import net.rsprot.protocol.game.incoming.codec.buttons.If1ButtonDecoder
import net.rsprot.protocol.game.incoming.codec.buttons.IfButtonDDecoder
import net.rsprot.protocol.game.incoming.codec.buttons.IfButtonTDecoder
import net.rsprot.protocol.game.incoming.codec.buttons.IfButtonXDecoder
import net.rsprot.protocol.game.incoming.codec.buttons.IfScriptTriggerDecoder
import net.rsprot.protocol.game.incoming.codec.buttons.IfSubOpDecoder
import net.rsprot.protocol.game.incoming.codec.clan.AffinedClanSettingsAddBannedFromChannelDecoder
import net.rsprot.protocol.game.incoming.codec.clan.AffinedClanSettingsSetMutedFromChannelDecoder
import net.rsprot.protocol.game.incoming.codec.clan.ClanChannelFullRequestDecoder
import net.rsprot.protocol.game.incoming.codec.clan.ClanChannelKickUserDecoder
import net.rsprot.protocol.game.incoming.codec.clan.ClanSettingsFullRequestDecoder
import net.rsprot.protocol.game.incoming.codec.events.EventAppletFocusDecoder
import net.rsprot.protocol.game.incoming.codec.events.EventCameraPositionDecoder
import net.rsprot.protocol.game.incoming.codec.events.EventKeyboardDecoder
import net.rsprot.protocol.game.incoming.codec.events.EventMouseClickV1Decoder
import net.rsprot.protocol.game.incoming.codec.events.EventMouseMoveDecoder
import net.rsprot.protocol.game.incoming.codec.events.EventMouseScrollDecoder
import net.rsprot.protocol.game.incoming.codec.events.EventNativeMouseClickV2Decoder
import net.rsprot.protocol.game.incoming.codec.events.EventNativeMouseMoveDecoder
import net.rsprot.protocol.game.incoming.codec.friendchat.FriendChatJoinLeaveDecoder
import net.rsprot.protocol.game.incoming.codec.friendchat.FriendChatKickDecoder
import net.rsprot.protocol.game.incoming.codec.friendchat.FriendChatSetRankDecoder
import net.rsprot.protocol.game.incoming.codec.locs.ExamineLocV1Decoder
import net.rsprot.protocol.game.incoming.codec.locs.OpLoc1V1Decoder
import net.rsprot.protocol.game.incoming.codec.locs.OpLoc1V2Decoder
import net.rsprot.protocol.game.incoming.codec.locs.OpLoc2V1Decoder
import net.rsprot.protocol.game.incoming.codec.locs.OpLoc2V2Decoder
import net.rsprot.protocol.game.incoming.codec.locs.OpLoc3V1Decoder
import net.rsprot.protocol.game.incoming.codec.locs.OpLoc3V2Decoder
import net.rsprot.protocol.game.incoming.codec.locs.OpLoc4V1Decoder
import net.rsprot.protocol.game.incoming.codec.locs.OpLoc4V2Decoder
import net.rsprot.protocol.game.incoming.codec.locs.OpLoc5V1Decoder
import net.rsprot.protocol.game.incoming.codec.locs.OpLoc5V2Decoder
import net.rsprot.protocol.game.incoming.codec.locs.OpLocTV2Decoder
import net.rsprot.protocol.game.incoming.codec.messaging.MessagePrivateDecoder
import net.rsprot.protocol.game.incoming.codec.messaging.MessagePublicDecoder
import net.rsprot.protocol.game.incoming.codec.misc.client.ConnectionTelemetryDecoder
import net.rsprot.protocol.game.incoming.codec.misc.client.DetectModifiedClientDecoder
import net.rsprot.protocol.game.incoming.codec.misc.client.IdleDecoder
import net.rsprot.protocol.game.incoming.codec.misc.client.MapBuildCompleteDecoder
import net.rsprot.protocol.game.incoming.codec.misc.client.MembershipPromotionEligibilityDecoder
import net.rsprot.protocol.game.incoming.codec.misc.client.NoTimeoutDecoder
import net.rsprot.protocol.game.incoming.codec.misc.client.RSevenStatusDecoder
import net.rsprot.protocol.game.incoming.codec.misc.client.ReflectionCheckReplyDecoder
import net.rsprot.protocol.game.incoming.codec.misc.client.SendPingReplyDecoder
import net.rsprot.protocol.game.incoming.codec.misc.client.SoundJingleEndDecoder
import net.rsprot.protocol.game.incoming.codec.misc.client.WindowStatusDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.BugReportDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.ClickWorldMapDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.ClientCheatDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.CloseModalDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.ExitFreecamDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.HiscoreRequestDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.IfCrmViewOpDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.MoveGameClickDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.MoveMinimapClickDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.SendSnapshotDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.SetChatFilterSettingsDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.SetHeadingDecoder
import net.rsprot.protocol.game.incoming.codec.misc.user.TeleportDecoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpc1V1Decoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpc1V2Decoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpc2V1Decoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpc2V2Decoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpc3V1Decoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpc3V2Decoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpc4V1Decoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpc4V2Decoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpc5V1Decoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpc5V2Decoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpc6Decoder
import net.rsprot.protocol.game.incoming.codec.npcs.OpNpcTV2Decoder
import net.rsprot.protocol.game.incoming.codec.objs.ExamineObjV2Decoder
import net.rsprot.protocol.game.incoming.codec.objs.OpObj1V1Decoder
import net.rsprot.protocol.game.incoming.codec.objs.OpObj1V2Decoder
import net.rsprot.protocol.game.incoming.codec.objs.OpObj2V1Decoder
import net.rsprot.protocol.game.incoming.codec.objs.OpObj2V2Decoder
import net.rsprot.protocol.game.incoming.codec.objs.OpObj3V1Decoder
import net.rsprot.protocol.game.incoming.codec.objs.OpObj3V2Decoder
import net.rsprot.protocol.game.incoming.codec.objs.OpObj4V1Decoder
import net.rsprot.protocol.game.incoming.codec.objs.OpObj4V2Decoder
import net.rsprot.protocol.game.incoming.codec.objs.OpObj5V1Decoder
import net.rsprot.protocol.game.incoming.codec.objs.OpObj5V2Decoder
import net.rsprot.protocol.game.incoming.codec.objs.OpObjTV2Decoder
import net.rsprot.protocol.game.incoming.codec.players.OpPlayer1Decoder
import net.rsprot.protocol.game.incoming.codec.players.OpPlayer2Decoder
import net.rsprot.protocol.game.incoming.codec.players.OpPlayer3Decoder
import net.rsprot.protocol.game.incoming.codec.players.OpPlayer4Decoder
import net.rsprot.protocol.game.incoming.codec.players.OpPlayer5Decoder
import net.rsprot.protocol.game.incoming.codec.players.OpPlayer6Decoder
import net.rsprot.protocol.game.incoming.codec.players.OpPlayer7Decoder
import net.rsprot.protocol.game.incoming.codec.players.OpPlayer8Decoder
import net.rsprot.protocol.game.incoming.codec.players.OpPlayerTV2Decoder
import net.rsprot.protocol.game.incoming.codec.resumed.ResumePCountDialogDecoder
import net.rsprot.protocol.game.incoming.codec.resumed.ResumePLongDialogDecoder
import net.rsprot.protocol.game.incoming.codec.resumed.ResumePNameDialogDecoder
import net.rsprot.protocol.game.incoming.codec.resumed.ResumePObjDialogDecoder
import net.rsprot.protocol.game.incoming.codec.resumed.ResumePStringDialogDecoder
import net.rsprot.protocol.game.incoming.codec.resumed.ResumePauseButtonDecoder
import net.rsprot.protocol.game.incoming.codec.social.FriendListAddDecoder
import net.rsprot.protocol.game.incoming.codec.social.FriendListDelDecoder
import net.rsprot.protocol.game.incoming.codec.social.IgnoreListAddDecoder
import net.rsprot.protocol.game.incoming.codec.social.IgnoreListDelDecoder
import net.rsprot.protocol.game.incoming.codec.worldentities.OpWorldEntity1Decoder
import net.rsprot.protocol.game.incoming.codec.worldentities.OpWorldEntity2Decoder
import net.rsprot.protocol.game.incoming.codec.worldentities.OpWorldEntity3Decoder
import net.rsprot.protocol.game.incoming.codec.worldentities.OpWorldEntity4Decoder
import net.rsprot.protocol.game.incoming.codec.worldentities.OpWorldEntity5Decoder
import net.rsprot.protocol.game.incoming.codec.worldentities.OpWorldEntity6Decoder
import net.rsprot.protocol.game.incoming.codec.worldentities.OpWorldEntityTDecoder
import net.rsprot.protocol.message.codec.incoming.MessageDecoderRepository
import net.rsprot.protocol.message.codec.incoming.MessageDecoderRepositoryBuilder

public object DesktopGameMessageDecoderRepository {
    @ExperimentalStdlibApi
    public fun build(huffmanCodecProvider: HuffmanCodecProvider): MessageDecoderRepository<GameClientProt> {
        val protRepository = ProtRepository.of<GameClientProt>()
        val builder =
            MessageDecoderRepositoryBuilder(
                protRepository,
            ).apply {
                bind(If1ButtonDecoder())
                bind(IfButtonXDecoder())
                bind(IfSubOpDecoder())
                bind(IfButtonDDecoder())
                bind(IfButtonTDecoder())
                bind(IfScriptTriggerDecoder())

                bind(OpNpc1V1Decoder())
                bind(OpNpc2V1Decoder())
                bind(OpNpc3V1Decoder())
                bind(OpNpc4V1Decoder())
                bind(OpNpc5V1Decoder())
                bind(OpNpc1V2Decoder())
                bind(OpNpc2V2Decoder())
                bind(OpNpc3V2Decoder())
                bind(OpNpc4V2Decoder())
                bind(OpNpc5V2Decoder())
                bind(OpNpc6Decoder())
                bind(OpNpcTV2Decoder())

                bind(OpLoc1V1Decoder())
                bind(OpLoc2V1Decoder())
                bind(OpLoc3V1Decoder())
                bind(OpLoc4V1Decoder())
                bind(OpLoc5V1Decoder())
                bind(OpLoc1V2Decoder())
                bind(OpLoc2V2Decoder())
                bind(OpLoc3V2Decoder())
                bind(OpLoc4V2Decoder())
                bind(OpLoc5V2Decoder())
                bind(ExamineLocV1Decoder())
                bind(OpLocTV2Decoder())

                bind(OpObj1V1Decoder())
                bind(OpObj2V1Decoder())
                bind(OpObj3V1Decoder())
                bind(OpObj4V1Decoder())
                bind(OpObj5V1Decoder())
                bind(OpObj1V2Decoder())
                bind(OpObj2V2Decoder())
                bind(OpObj3V2Decoder())
                bind(OpObj4V2Decoder())
                bind(OpObj5V2Decoder())
                bind(ExamineObjV2Decoder())
                bind(OpObjTV2Decoder())

                bind(OpPlayer1Decoder())
                bind(OpPlayer2Decoder())
                bind(OpPlayer3Decoder())
                bind(OpPlayer4Decoder())
                bind(OpPlayer5Decoder())
                bind(OpPlayer6Decoder())
                bind(OpPlayer7Decoder())
                bind(OpPlayer8Decoder())
                bind(OpPlayerTV2Decoder())

                bind(OpWorldEntity1Decoder())
                bind(OpWorldEntity2Decoder())
                bind(OpWorldEntity3Decoder())
                bind(OpWorldEntity4Decoder())
                bind(OpWorldEntity5Decoder())
                bind(OpWorldEntity6Decoder())
                bind(OpWorldEntityTDecoder())

                bind(EventAppletFocusDecoder())
                bind(EventCameraPositionDecoder())
                bind(EventKeyboardDecoder())
                bind(EventMouseScrollDecoder())
                bind(EventMouseMoveDecoder())
                bind(EventNativeMouseMoveDecoder())
                bind(EventMouseClickV1Decoder())
                bind(EventNativeMouseClickV2Decoder())

                bind(ResumePauseButtonDecoder())
                bind(ResumePNameDialogDecoder())
                bind(ResumePStringDialogDecoder())
                bind(ResumePCountDialogDecoder())
                bind(ResumePLongDialogDecoder())
                bind(ResumePObjDialogDecoder())

                bind(FriendChatKickDecoder())
                bind(FriendChatSetRankDecoder())
                bind(FriendChatJoinLeaveDecoder())

                bind(ClanChannelFullRequestDecoder())
                bind(ClanSettingsFullRequestDecoder())
                bind(ClanChannelKickUserDecoder())
                bind(AffinedClanSettingsAddBannedFromChannelDecoder())
                bind(AffinedClanSettingsSetMutedFromChannelDecoder())

                bind(FriendListAddDecoder())
                bind(FriendListDelDecoder())
                bind(IgnoreListAddDecoder())
                bind(IgnoreListDelDecoder())

                bind(MessagePublicDecoder(huffmanCodecProvider))
                bind(MessagePrivateDecoder(huffmanCodecProvider))

                bind(MoveGameClickDecoder())
                bind(MoveMinimapClickDecoder())
                bind(ClientCheatDecoder())
                bind(SetChatFilterSettingsDecoder())
                bind(SetHeadingDecoder())
                bind(ClickWorldMapDecoder())
                bind(ExitFreecamDecoder())
                bind(CloseModalDecoder())
                bind(TeleportDecoder())
                bind(BugReportDecoder())
                bind(SendSnapshotDecoder())
                bind(HiscoreRequestDecoder())
                bind(IfCrmViewOpDecoder())

                bind(ConnectionTelemetryDecoder())
                bind(SendPingReplyDecoder())
                bind(DetectModifiedClientDecoder())
                bind(ReflectionCheckReplyDecoder())
                bind(NoTimeoutDecoder())
                bind(IdleDecoder())
                bind(MapBuildCompleteDecoder())
                bind(MembershipPromotionEligibilityDecoder())
                bind(SoundJingleEndDecoder())
                bind(WindowStatusDecoder())
                bind(RSevenStatusDecoder())
            }
        return builder.build()
    }
}
