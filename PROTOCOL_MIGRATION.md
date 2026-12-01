# Protocol naming migration

This reference maps the names before the protocol naming refactor to their final
names. It covers RSProt's OSRS revisions **221–243**, using commit `ecd349fe9`
(the revision 243 release before this cleanup) as the starting point.

The **Revisions** column identifies the RSProt artifact revisions in which the old
name had that meaning. It is not the lifetime of the underlying client packet.
Choose the row for the revision you use: the same old name can refer to different
variants in different revisions.

The first variant has **no `V1` / `_V1` suffix**; later variants use `V2` / `_V2`
and above. Apply the mappings as one migration, rather than repeatedly replacing
names in the output of an earlier replacement. For example, old
`LocAddChangeV1`, `LocAddChangeV2`, and `LocAddChangeV3` become `LocAddChangeV2`,
`LocAddChangeV3`, and `LocAddChangeV4`, respectively.

Class names below are simple names in their existing packages. Update imports,
constructor calls, type references, and any packet-name strings you maintain.
These are exact-name mappings: separate packets such as `OBJ_ADD_SPECIFIC` and
`ObjAddSpecific` are unaffected by the `OBJ_ADD` / `ObjAdd` rename.

## Outgoing prot names

This includes enum entries and protocol ID constants. Some entries are zone-only
variants; an ID constant such as `UNHANDLED` does not imply a public message class.

| Old name | New name | Revisions |
| --- | --- | --- |
| `CAM_LOOKAT_V1` | `CAM_LOOKAT` | 236 |
| `CAM_MOVETO_ARC_V1` | `CAM_MOVETO_ARC` | 236 |
| `CAM_MOVETO_CYCLES_V1` | `CAM_MOVETO_CYCLES` | 236 |
| `CAM_MOVETO_EASED` | `CAM_MOVETO_CYCLES` | 221–222 |
| `CAM_MOVETO_EASED_CIRCULAR` | `CAM_MOVETO_ARC` | 221–222 |
| `CAM_MOVETO_V1` | `CAM_MOVETO` | 236 |
| `CAM_ROTATETO_COORDINATE_V1` | `CAM_ROTATETO_COORDINATE` | 236 |
| `CAM_TARGET` | `CAM_TARGET_V2` | 223–225 |
| `CAM_TARGET_OLD` | `CAM_TARGET` | 223–225 |
| `CAM_TARGET_V1` | `CAM_TARGET` | 226 |
| `CAM_TARGET_V3` | `CAM_TARGET_V2` | 229–243 |
| `CAM_TARGET_V4` | `CAM_TARGET_V3` | 238–243 |
| `IF_RESYNC_V1` | `IF_RESYNC` | 231 |
| `IF_SETEVENTS_V1` | `IF_SETEVENTS` | 231 |
| `IF_SETMODEL_V1` | `IF_SETMODEL` | 237 |
| `LOC_ADD_CHANGE` | `LOC_ADD_CHANGE_V2` | 221–227 |
| `LOC_ADD_CHANGE_V1` | `LOC_ADD_CHANGE_V2` | 228 |
| `LOC_ADD_CHANGE_V2` | `LOC_ADD_CHANGE_V3` | 228–243 |
| `LOC_ADD_CHANGE_V3` | `LOC_ADD_CHANGE_V4` | 242–243 |
| `MAP_PROJANIM` | `MAP_PROJANIM_V4` | 221–230 |
| `MAP_PROJANIM_V1` | `MAP_PROJANIM_V4` | 231 |
| `MAP_PROJANIM_V2` | `MAP_PROJANIM_V5` | 231–243 |
| `MIDI_SONG` | `MIDI_SONG_V2` | 221–225 |
| `MIDI_SONG_OLD` | `MIDI_SONG` | 221–225 |
| `MIDI_SONG_V1` | `MIDI_SONG` | 226 |
| `NPC_INFO_LARGE` | `NPC_INFO_LARGE_V4` | 221–225 |
| `NPC_INFO_SMALL` | `NPC_INFO_SMALL_V4` | 221–225 |
| `NPC_SPOTANIM_SPECIFIC` | `NPC_SPOTANIM_SPECIFIC_V2` | 221–243 |
| `OBJ_ADD` | `OBJ_ADD_V3` | 221–243 |
| `OBJ_COUNT` | `OBJ_COUNT_V2` | 221–243 |
| `OBJ_CUSTOMISE_SPECIFIC_V1` | `OBJ_CUSTOMISE_SPECIFIC` | 241–243 |
| `OBJ_DEL` | `OBJ_DEL_V3` | 221–243 |
| `PLAYER_INFO` | `PLAYER_INFO_V2` | 221–243 |
| `PLAYER_SPOTANIM_SPECIFIC` | `PLAYER_SPOTANIM_SPECIFIC_V2` | 221–243 |
| `PROJANIM_SPECIFIC` | `PROJANIM_SPECIFIC_V3` | 221–224 |
| `PROJANIM_SPECIFIC` | `PROJANIM_SPECIFIC_V4` | 225 |
| `PROJANIM_SPECIFIC_OLD` | `PROJANIM_SPECIFIC_V2` | 221–224 |
| `PROJANIM_SPECIFIC_OLD` | `PROJANIM_SPECIFIC_V3` | 225 |
| `PROJANIM_SPECIFIC_OLD_OLD` | `PROJANIM_SPECIFIC_V2` | 225 |
| `PROJANIM_SPECIFIC_V1` | `PROJANIM_SPECIFIC_V2` | 226 |
| `PROJANIM_SPECIFIC_V2` | `PROJANIM_SPECIFIC_V3` | 226 |
| `PROJANIM_SPECIFIC_V3` | `PROJANIM_SPECIFIC_V4` | 226–231 |
| `PROJANIM_SPECIFIC_V4` | `PROJANIM_SPECIFIC_V5` | 231–243 |
| `REBUILD_NORMAL` | `REBUILD_NORMAL_V2` | 221–236 |
| `REBUILD_NORMAL_V1` | `REBUILD_NORMAL_V2` | 237 |
| `REBUILD_NORMAL_V2` | `REBUILD_NORMAL_V3` | 237–243 |
| `REBUILD_REGION_V1` | `REBUILD_REGION` | 237 |
| `REBUILD_WORLDENTITY_V2` | `REBUILD_WORLDENTITY` | 225–228 |
| `REBUILD_WORLDENTITY_V3` | `REBUILD_WORLDENTITY` | 229–237 |
| `REBUILD_WORLDENTITY_V4` | `REBUILD_WORLDENTITY_V2` | 237–243 |
| `SET_ACTIVE_WORLD_V1` | `SET_ACTIVE_WORLD` | 229–230 |
| `SET_MAP_FLAG_V1` | `SET_MAP_FLAG` | 236 |
| `SOUND_AREA` | `SOUND_AREA_V2` | 221–243 |
| `UNHANDLED` | `UNKNOWN` | 240–243 |
| `UPDATE_FRIENDCHAT_CHANNEL_FULL_V1` | `UPDATE_FRIENDCHAT_CHANNEL_FULL` | 221–226 |
| `UPDATE_REBOOT_TIMER_V1` | `UPDATE_REBOOT_TIMER` | 236 |
| `UPDATE_RUNENERGY` | `UPDATE_RUNENERGY_V2` | 221–243 |
| `UPDATE_STAT` | `UPDATE_STAT_V2` | 221–225 |
| `UPDATE_STAT_OLD` | `UPDATE_STAT` | 221–225 |
| `UPDATE_STAT_V1` | `UPDATE_STAT` | 226 |
| `UPDATE_STOCKMARKET_SLOT_V1` | `UPDATE_STOCKMARKET_SLOT` | 241–243 |
| `UPDATE_TRADINGPOST_V1` | `UPDATE_TRADINGPOST` | 241–243 |
| `UPDATE_ZONE_FULL_FOLLOWS` | `UPDATE_ZONE_FULL_FOLLOWS_V2` | 221–243 |
| `UPDATE_ZONE_PARTIAL_ENCLOSED` | `UPDATE_ZONE_PARTIAL_ENCLOSED_V2` | 221–243 |
| `UPDATE_ZONE_PARTIAL_FOLLOWS` | `UPDATE_ZONE_PARTIAL_FOLLOWS_V2` | 221–243 |
| `WORLDENTITY_INFO` | `WORLDENTITY_INFO_V2` | 225 |
| `WORLDENTITY_INFO_OLD` | `WORLDENTITY_INFO` | 225 |
| `WORLDENTITY_INFO_V1` | `WORLDENTITY_INFO` | 226 |

## Incoming prot names

| Old name | New name | Revisions |
| --- | --- | --- |
| `EVENT_MOUSE_CLICK_V1` | `EVENT_MOUSE_CLICK` | 232–243 |
| `EVENT_MOUSE_CLICK_V2` | `EVENT_NATIVE_MOUSE_CLICK_V2` | 232–243 |
| `EVENT_NATIVE_MOUSE_CLICK_V1` | `EVENT_NATIVE_MOUSE_CLICK` | 235–237 |
| `OPLOC1_V1` | `OPLOC1` | 237 |
| `OPLOC2_V1` | `OPLOC2` | 237 |
| `OPLOC3_V1` | `OPLOC3` | 237 |
| `OPLOC4_V1` | `OPLOC4` | 237 |
| `OPLOC5_V1` | `OPLOC5` | 237 |
| `OPLOC6` | `EXAMINE_LOC` | 221–241 |
| `OPLOC6_V1` | `EXAMINE_LOC` | 242–243 |
| `OPLOC6_V2` | `EXAMINE_LOC_V2` | 242–243 |
| `OPLOCT` | `OPLOCT_V2` | 221–241 |
| `OPLOCT_V1` | `OPLOCT_V2` | 242–243 |
| `OPLOCT_V2` | `OPLOCT_V3` | 242–243 |
| `OPLOCU_V1` | `OPLOCU` | 242–243 |
| `OPNPC1_V1` | `OPNPC1` | 237 |
| `OPNPC2_V1` | `OPNPC2` | 237 |
| `OPNPC3_V1` | `OPNPC3` | 237 |
| `OPNPC4_V1` | `OPNPC4` | 237 |
| `OPNPC5_V1` | `OPNPC5` | 237 |
| `OPNPC6` | `EXAMINE_NPC` | 221–243 |
| `OPNPCT` | `OPNPCT_V2` | 221–243 |
| `OPOBJ1_V1` | `OPOBJ1` | 237 |
| `OPOBJ2_V1` | `OPOBJ2` | 237 |
| `OPOBJ3_V1` | `OPOBJ3` | 237 |
| `OPOBJ4_V1` | `OPOBJ4` | 237 |
| `OPOBJ5_V1` | `OPOBJ5` | 237 |
| `OPOBJ6` | `EXAMINE_OBJ_V2` | 221–243 |
| `OPOBJT` | `OPOBJT_V2` | 221–243 |
| `OPPLAYERT` | `OPPLAYERT_V2` | 221–243 |
| `UPDATE_PLAYER_MODEL` | `UPDATE_PLAYER_MODEL_V2` | 224–225 |
| `UPDATE_PLAYER_MODEL_OLD` | `UPDATE_PLAYER_MODEL` | 224–225 |
| `UPDATE_PLAYER_MODEL_V1` | `UPDATE_PLAYER_MODEL` | 226 |

## Concrete packet classes and supporting types

This table lists actual declarations, separately from the removed aliases below.
For example, the packet class `PlayerInfoPacket` changes to `PlayerInfoV2Packet`;
the separate `PlayerInfo` interface keeps its name.

| Old name | New name | Revisions |
| --- | --- | --- |
| `CamLookAtV1` | `CamLookAt` | 236 |
| `CamMoveToArcV1` | `CamMoveToArc` | 236 |
| `CamMoveToCyclesV1` | `CamMoveToCycles` | 236 |
| `CamMoveToEased` | `CamMoveToCycles` | 221–222 |
| `CamMoveToEasedCircular` | `CamMoveToArc` | 221–222 |
| `CamMoveToV1` | `CamMoveTo` | 236 |
| `CamRotateToCoordinateV1` | `CamRotateToCoordinate` | 236 |
| `CamTarget` | `CamTargetV2` | 223–225 |
| `CamTargetOld` | `CamTarget` | 223–225 |
| `CamTargetV1` | `CamTarget` | 226 |
| `CamTargetV3` | `CamTargetV2` | 229–243 |
| `CamTargetV4` | `CamTargetV3` | 238–243 |
| `ClanSettingsDelta.AddMemberV1Update` | `ClanSettingsDelta.AddMemberUpdate` | 223–243 |
| `EventMouseClickV1` | `EventMouseClick` | 232–243 |
| `EventMouseClickV2` | `EventNativeMouseClickV2` | 232–243 |
| `IfResyncV1` | `IfResync` | 231 |
| `IfSetEventsV1` | `IfSetEvents` | 231 |
| `IfSetModelV1` | `IfSetModel` | 237 |
| `LocAddChange` | `LocAddChangeV2` | 221–227 |
| `LocAddChangeV1` | `LocAddChangeV2` | 228 |
| `LocAddChangeV2` | `LocAddChangeV3` | 228–243 |
| `LocAddChangeV3` | `LocAddChangeV4` | 242–243 |
| `MapProjAnim` | `MapProjAnimV4` | 221–230 |
| `MapProjAnimV1` | `MapProjAnimV4` | 231 |
| `MapProjAnimV2` | `MapProjAnimV5` | 231–243 |
| `MidiSong` | `MidiSongV2` | 221–225 |
| `MidiSongOld` | `MidiSong` | 221–225 |
| `MidiSongV1` | `MidiSong` | 226 |
| `NpcInfoLarge` | `NpcInfoLargeV4` | 221–225 |
| `NpcInfoSmall` | `NpcInfoSmallV4` | 221–225 |
| `NpcSpotAnimSpecific` | `NpcSpotAnimSpecificV2` | 221–243 |
| `ObjAdd` | `ObjAddV3` | 221–243 |
| `ObjCount` | `ObjCountV2` | 221–243 |
| `ObjCustomiseSpecificV1` | `ObjCustomiseSpecific` | 241–243 |
| `ObjDel` | `ObjDelV3` | 221–243 |
| `OpLoc6` | `ExamineLoc` | 221–241 |
| `OpLoc6V1` | `ExamineLoc` | 242–243 |
| `OpLoc6V2` | `ExamineLocV2` | 242–243 |
| `OpLocT` | `OpLocTV2` | 221–241 |
| `OpLocTV1` | `OpLocTV2` | 242–243 |
| `OpLocTV2` | `OpLocTV3` | 242–243 |
| `OpLocV1` | `OpLoc` | 237 |
| `OpNpc6` | `ExamineNpc` | 221–243 |
| `OpNpcT` | `OpNpcTV2` | 221–243 |
| `OpNpcV1` | `OpNpc` | 237 |
| `OpObj6` | `ExamineObjV2` | 221–243 |
| `OpObjT` | `OpObjTV2` | 221–243 |
| `OpObjV1` | `OpObj` | 237 |
| `OpPlayerT` | `OpPlayerTV2` | 221–243 |
| `PlayerInfoPacket` | `PlayerInfoV2Packet` | 221–243 |
| `PlayerSpotAnimSpecific` | `PlayerSpotAnimSpecificV2` | 221–243 |
| `ProjAnimSpecific` | `ProjAnimSpecificV3` | 221–224 |
| `ProjAnimSpecific` | `ProjAnimSpecificV4` | 225 |
| `ProjAnimSpecificV3` | `ProjAnimSpecificV4` | 226–231 |
| `ProjAnimSpecificV4` | `ProjAnimSpecificV5` | 231–243 |
| `RebuildLoginV1` | `RebuildLogin` | 237 |
| `RebuildNormal` | `RebuildNormalV2` | 221–236 |
| `RebuildNormalV1` | `RebuildNormalV2` | 237 |
| `RebuildNormalV2` | `RebuildNormalV3` | 237–243 |
| `RebuildRegionV1` | `RebuildRegion` | 237 |
| `RebuildWorldEntityV2` | `RebuildWorldEntity` | 225–228 |
| `RebuildWorldEntityV3` | `RebuildWorldEntity` | 229–237 |
| `RebuildWorldEntityV4` | `RebuildWorldEntityV2` | 237–243 |
| `SetActiveWorldV1` | `SetActiveWorld` | 229–230 |
| `SetMapFlagV1` | `SetMapFlag` | 236–243 |
| `SoundArea` | `SoundAreaV2` | 221–243 |
| `StaticRebuildMessageV1` | `StaticRebuildMessage` | 237 |
| `UpdateFriendChatChannelFull` | `FriendChatChannelFullJoinUpdate` | 221–243 |
| `UpdateFriendChatChannelFullV1` | `UpdateFriendChatChannelFull` | 221–226 |
| `UpdatePlayerModelOld` | `UpdatePlayerModel` | 224–225 |
| `UpdatePlayerModelV1` | `UpdatePlayerModel` | 226 |
| `UpdateRebootTimerV1` | `UpdateRebootTimer` | 236–243 |
| `UpdateRunEnergy` | `UpdateRunEnergyV2` | 221–243 |
| `UpdateStat` | `UpdateStatV2` | 221–225 |
| `UpdateStatOld` | `UpdateStat` | 221–225 |
| `UpdateStatV1` | `UpdateStat` | 226 |
| `UpdateStockMarketSlotV1` | `UpdateStockMarketSlot` | 241–243 |
| `UpdateTradingPostV1` | `UpdateTradingPost` | 241–243 |
| `UpdateZoneFullFollows` | `UpdateZoneFullFollowsV2` | 221–243 |
| `UpdateZonePartialEnclosed` | `UpdateZonePartialEnclosedV2` | 221–243 |
| `UpdateZonePartialFollows` | `UpdateZonePartialFollowsV2` | 221–243 |
| `WorldEntityInfoPacket` | `WorldEntityInfoV2Packet` | 225 |
| `WorldEntityInfoV4Packet` | `WorldEntityInfoV5Packet` | 229–232 |

## Encoder and decoder classes

These mappings are explicit because codec names do not always follow the model
name mechanically. In particular, the desktop prefix was removed from the
partial-enclosed zone encoder, and the old `CamMoveToArc` codec gained an
`Encoder` suffix.

| Old name | New name | Revisions |
| --- | --- | --- |
| `CamLookAtV1Encoder` | `CamLookAtEncoder` | 236 |
| `CamMoveToArc` | `CamMoveToArcEncoder` | 223–235 |
| `CamMoveToArcV1Encoder` | `CamMoveToArcEncoder` | 236 |
| `CamMoveToCyclesV1Encoder` | `CamMoveToCyclesEncoder` | 236 |
| `CamMoveToEasedCircularEncoder` | `CamMoveToArcEncoder` | 221–222 |
| `CamMoveToEasedEncoder` | `CamMoveToCyclesEncoder` | 221–222 |
| `CamMoveToV1Encoder` | `CamMoveToEncoder` | 236 |
| `CamRotateToCoordinateV1Encoder` | `CamRotateToCoordinateEncoder` | 236 |
| `CamTargetEncoder` | `CamTargetV2Encoder` | 223–225 |
| `CamTargetOldEncoder` | `CamTargetEncoder` | 223–225 |
| `CamTargetV1Encoder` | `CamTargetEncoder` | 226 |
| `CamTargetV3Encoder` | `CamTargetV2Encoder` | 229–243 |
| `CamTargetV4Encoder` | `CamTargetV3Encoder` | 238–243 |
| `DesktopUpdateZonePartialEnclosedEncoder` | `UpdateZonePartialEnclosedV2Encoder` | 221–243 |
| `EventMouseClickV1Decoder` | `EventMouseClickDecoder` | 232–243 |
| `EventMouseClickV2Decoder` | `EventNativeMouseClickV2Decoder` | 232–243 |
| `IfResyncV1Encoder` | `IfResyncEncoder` | 231 |
| `IfSetEventsV1Encoder` | `IfSetEventsEncoder` | 231 |
| `IfSetModelV1Encoder` | `IfSetModelEncoder` | 237 |
| `LocAddChangeEncoder` | `LocAddChangeV2Encoder` | 221–227 |
| `LocAddChangeV1Encoder` | `LocAddChangeV2Encoder` | 228 |
| `LocAddChangeV2Encoder` | `LocAddChangeV3Encoder` | 228–243 |
| `LocAddChangeV3Encoder` | `LocAddChangeV4Encoder` | 242–243 |
| `MapProjAnimEncoder` | `MapProjAnimV4Encoder` | 221–230 |
| `MapProjAnimV1Encoder` | `MapProjAnimV4Encoder` | 231 |
| `MapProjAnimV2Encoder` | `MapProjAnimV5Encoder` | 231–243 |
| `MidiSongEncoder` | `MidiSongV2Encoder` | 221–225 |
| `MidiSongOldEncoder` | `MidiSongEncoder` | 221–225 |
| `MidiSongV1Encoder` | `MidiSongEncoder` | 226 |
| `NpcInfoLargeEncoder` | `NpcInfoLargeV4Encoder` | 221–225 |
| `NpcInfoSmallEncoder` | `NpcInfoSmallV4Encoder` | 221–225 |
| `NpcSpotAnimSpecificEncoder` | `NpcSpotAnimSpecificV2Encoder` | 221–243 |
| `ObjAddEncoder` | `ObjAddV3Encoder` | 221–243 |
| `ObjCountEncoder` | `ObjCountV2Encoder` | 221–243 |
| `ObjCustomiseSpecificV1Encoder` | `ObjCustomiseSpecificEncoder` | 241–243 |
| `ObjDelEncoder` | `ObjDelV3Encoder` | 221–243 |
| `OpLoc1V1Decoder` | `OpLoc1Decoder` | 237 |
| `OpLoc2V1Decoder` | `OpLoc2Decoder` | 237 |
| `OpLoc3V1Decoder` | `OpLoc3Decoder` | 237 |
| `OpLoc4V1Decoder` | `OpLoc4Decoder` | 237 |
| `OpLoc5V1Decoder` | `OpLoc5Decoder` | 237 |
| `OpLoc6Decoder` | `ExamineLocDecoder` | 221–241 |
| `OpLoc6V1Decoder` | `ExamineLocDecoder` | 242–243 |
| `OpLoc6V2Decoder` | `ExamineLocV2Decoder` | 242–243 |
| `OpLocTDecoder` | `OpLocTV2Decoder` | 221–241 |
| `OpLocTV1Decoder` | `OpLocTV2Decoder` | 242–243 |
| `OpLocTV2Decoder` | `OpLocTV3Decoder` | 242–243 |
| `OpNpc1V1Decoder` | `OpNpc1Decoder` | 237 |
| `OpNpc2V1Decoder` | `OpNpc2Decoder` | 237 |
| `OpNpc3V1Decoder` | `OpNpc3Decoder` | 237 |
| `OpNpc4V1Decoder` | `OpNpc4Decoder` | 237 |
| `OpNpc5V1Decoder` | `OpNpc5Decoder` | 237 |
| `OpNpc6Decoder` | `ExamineNpcDecoder` | 221–243 |
| `OpNpcTDecoder` | `OpNpcTV2Decoder` | 221–243 |
| `OpObj1V1Decoder` | `OpObj1Decoder` | 237 |
| `OpObj2V1Decoder` | `OpObj2Decoder` | 237 |
| `OpObj3V1Decoder` | `OpObj3Decoder` | 237 |
| `OpObj4V1Decoder` | `OpObj4Decoder` | 237 |
| `OpObj5V1Decoder` | `OpObj5Decoder` | 237 |
| `OpObj6Decoder` | `ExamineObjV2Decoder` | 221–243 |
| `OpObjTDecoder` | `OpObjTV2Decoder` | 221–243 |
| `OpPlayerTDecoder` | `OpPlayerTV2Decoder` | 221–243 |
| `PlayerInfoEncoder` | `PlayerInfoV2Encoder` | 221–243 |
| `PlayerSpotAnimSpecificEncoder` | `PlayerSpotAnimSpecificV2Encoder` | 221–243 |
| `ProjAnimSpecificEncoder` | `ProjAnimSpecificV3Encoder` | 221–224 |
| `ProjAnimSpecificEncoder` | `ProjAnimSpecificV4Encoder` | 225 |
| `ProjAnimSpecificV3Encoder` | `ProjAnimSpecificV4Encoder` | 226–231 |
| `ProjAnimSpecificV4Encoder` | `ProjAnimSpecificV5Encoder` | 231–243 |
| `RebuildNormalEncoder` | `RebuildNormalV2Encoder` | 221–236 |
| `RebuildNormalV1Encoder` | `RebuildNormalV2Encoder` | 237 |
| `RebuildNormalV2Encoder` | `RebuildNormalV3Encoder` | 237–243 |
| `RebuildRegionV1Encoder` | `RebuildRegionEncoder` | 237 |
| `RebuildWorldEntityV2Encoder` | `RebuildWorldEntityEncoder` | 225–228 |
| `RebuildWorldEntityV3Encoder` | `RebuildWorldEntityEncoder` | 229–237 |
| `RebuildWorldEntityV4Encoder` | `RebuildWorldEntityV2Encoder` | 237–243 |
| `SetActiveWorldV1Encoder` | `SetActiveWorldEncoder` | 229–230 |
| `SetMapFlagV1Encoder` | `SetMapFlagEncoder` | 236 |
| `SoundAreaEncoder` | `SoundAreaV2Encoder` | 221–243 |
| `UpdateFriendChatChannelFullV1Encoder` | `UpdateFriendChatChannelFullEncoder` | 221–226 |
| `UpdatePlayerModelDecoderOld` | `UpdatePlayerModelDecoder` | 224–225 |
| `UpdatePlayerModelDecoderV1` | `UpdatePlayerModelDecoder` | 226 |
| `UpdateRebootTimerV1Encoder` | `UpdateRebootTimerEncoder` | 236 |
| `UpdateRunEnergyEncoder` | `UpdateRunEnergyV2Encoder` | 221–243 |
| `UpdateStatEncoder` | `UpdateStatV2Encoder` | 221–225 |
| `UpdateStatOldEncoder` | `UpdateStatEncoder` | 221–225 |
| `UpdateStatV1Encoder` | `UpdateStatEncoder` | 226 |
| `UpdateStockMarketSlotV1Encoder` | `UpdateStockMarketSlotEncoder` | 241–243 |
| `UpdateTradingPostV1Encoder` | `UpdateTradingPostEncoder` | 241–243 |
| `UpdateZoneFullFollowsEncoder` | `UpdateZoneFullFollowsV2Encoder` | 221–243 |
| `UpdateZonePartialFollowsEncoder` | `UpdateZonePartialFollowsV2Encoder` | 221–243 |
| `WorldEntityInfoEncoder` | `WorldEntityInfoV2Encoder` | 225 |

## Removed deprecated type aliases

If you used one of these aliases, use the final concrete type shown here.
These replacements include any subsequent version renaming of the alias target.
They must not be confused with the concrete-class mappings above: for example,
`CamTarget` was a concrete class in early revisions and an alias in later ones.

An identical old and new spelling means the alias was replaced by the concrete
type with that name; no class-name change is needed for that row.

| Old name | New name | Revisions |
| --- | --- | --- |
| `CamLookAt` | `CamLookAt` | 236 |
| `CamLookAt` | `CamLookAtV2` | 237–238 |
| `CamLookAt` | `CamLookAtV3` | 239–243 |
| `CamLookAtV2` | `CamLookAtV3` | 241–243 |
| `CamMoveTo` | `CamMoveTo` | 236 |
| `CamMoveTo` | `CamMoveToV2` | 237–238 |
| `CamMoveTo` | `CamMoveToV3` | 239–243 |
| `CamMoveToArc` | `CamMoveToArc` | 236 |
| `CamMoveToArc` | `CamMoveToArcV2` | 237–238 |
| `CamMoveToArc` | `CamMoveToArcV3` | 239–243 |
| `CamMoveToArcV2` | `CamMoveToArcV3` | 241–243 |
| `CamMoveToCycles` | `CamMoveToCycles` | 236 |
| `CamMoveToCycles` | `CamMoveToCyclesV2` | 237–238 |
| `CamMoveToCycles` | `CamMoveToCyclesV3` | 239–243 |
| `CamMoveToCyclesV2` | `CamMoveToCyclesV3` | 241–243 |
| `CamMoveToV2` | `CamMoveToV3` | 241–243 |
| `CamRotateToCoordinate` | `CamRotateToCoordinate` | 236 |
| `CamRotateToCoordinate` | `CamRotateToCoordinateV2` | 237–238 |
| `CamRotateToCoordinate` | `CamRotateToCoordinateV3` | 239–243 |
| `CamRotateToCoordinateV2` | `CamRotateToCoordinateV3` | 241–243 |
| `CamTarget` | `CamTargetV2` | 226–237 |
| `CamTarget` | `CamTargetV3` | 238–243 |
| `CamTargetOld` | `CamTarget` | 226 |
| `CamTargetV2` | `CamTargetV2` | 229–237 |
| `CamTargetV2` | `CamTargetV3` | 238–243 |
| `IfResync` | `IfResync` | 231 |
| `IfRunScript` | `IfScriptTrigger` | 231–243 |
| `IfSetEvents` | `IfSetEvents` | 231 |
| `IfSetModel` | `IfSetModelV2` | 237–243 |
| `LocAddChange` | `LocAddChangeV3` | 228–243 |
| `MapProjAnim` | `MapProjAnimV4` | 231 |
| `MidiSong` | `MidiSongV2` | 226–243 |
| `MidiSongOld` | `MidiSong` | 226 |
| `NpcInfoLarge` | `NpcInfoLargeV5` | 226–239 |
| `NpcInfoLarge` | `NpcInfoLargeV6` | 240–243 |
| `NpcInfoSmall` | `NpcInfoSmallV5` | 226–239 |
| `NpcInfoSmall` | `NpcInfoSmallV6` | 240–243 |
| `OpLoc` | `OpLocV2` | 237–243 |
| `OpNpc` | `OpNpcV2` | 237–243 |
| `OpObj` | `OpObjV2` | 237–243 |
| `ProjAnimSpecific` | `ProjAnimSpecificV4` | 226–231 |
| `RebuildLogin` | `RebuildLoginV2` | 237–243 |
| `RebuildNormal` | `RebuildNormalV3` | 237–243 |
| `RebuildRegion` | `RebuildRegionV2` | 237–243 |
| `RebuildWorldEntity` | `RebuildWorldEntity` | 229–236 |
| `RebuildWorldEntity` | `RebuildWorldEntityV2` | 237–243 |
| `SetActiveWorld` | `SetActiveWorldV2` | 229–243 |
| `SetMapFlag` | `SetMapFlag` | 236–243 |
| `UpdateRebootTimer` | `UpdateRebootTimer` | 236–243 |
| `UpdateStat` | `UpdateStatV2` | 226–243 |
| `UpdateStatOld` | `UpdateStat` | 226 |
| `WorldEntityInfoPacket` | `WorldEntityInfoV3Packet` | 226 |

## If you used an intermediate refactor build

The tables above describe the net change from the pre-refactor code, not each
intermediate commit. Some intermediate builds temporarily introduced first-variant
suffixes such as `CAM_TARGET_V1`, `SET_ACTIVE_WORLD_V1`, `REBUILD_WORLDENTITY_V1`,
`EXAMINE_LOC_V1`, and their corresponding classes/codecs. Their final first-variant
names are unversioned.

Do not remove `V1` indiscriminately from a pre-refactor checkout. For example,
old `LOC_ADD_CHANGE_V1` becomes `LOC_ADD_CHANGE_V2`, and old
`REBUILD_NORMAL_V1` becomes `REBUILD_NORMAL_V2`; consult the revision-scoped tables.

## Revision-dependent layouts

Canonical packet versions track the client prot family. A layout change made
in place by a client revision check does not necessarily create another prot
version. RSProt's models and codecs remain revision-specific.

- **Camera target:** the old `CAM_TARGET_V3` / `CamTargetV3` names used from
  revision 229 map to `CAM_TARGET_V2` / `CamTargetV2`. The old V4 names used from
  revision 238 map to V3. The earlier and later V2 payloads retain the appropriate
  fields for their revision.
- **Rebuild worldentity:** old V2 and V3 names map to the unversioned packet.
  The player initialization block disappears at revision 225 and the explicit
  world index disappears at revision 229, without creating new canonical prot
  versions. The XTEA-free layout introduced at revision 237 is V2 (formerly V4).
- **Worldentity info:** `WorldEntityInfoPacket` becomes `WorldEntityInfoV2Packet`
  specifically in revision 225. In revisions 229–232, the old
  `WorldEntityInfoV4Packet` becomes `WorldEntityInfoV5Packet`. The similarly named
  `WorldEntityInfo` interface is unchanged.
- **Native mouse clicks:** old `EVENT_MOUSE_CLICK_V2` / `EventMouseClickV2` names
  identify the newer native/shared format and become
  `EVENT_NATIVE_MOUSE_CLICK_V2` / `EventNativeMouseClickV2`. The older
  `EVENT_MOUSE_CLICK_V1` / `EventMouseClickV1` names become the unversioned mouse
  click names. The unversioned native mouse-click packet remains a separate format.
- **Examine packets:** old `OPNPC6`, `OPOBJ6`, and `OPLOC6` names become
  `EXAMINE_NPC`, `EXAMINE_OBJ_V2`, and `EXAMINE_LOC`, respectively. The location
  examine variant with a three-byte loc ID becomes `EXAMINE_LOC_V2`.

This document concerns naming and removed type aliases. It does not cover the
separate removal of deprecated constructors, methods, or overloads. Packet
opcodes, buffer transforms, and indexed-zone enum positions must not be changed
when applying these name replacements.
