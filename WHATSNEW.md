## What's New?

### Revision 243

#### Changes
- JS5 now uses 3 bytes to write the group id, pushing max group id from
65,535 to 16,777,215.

### Revision 242

#### Additions
- SET_WEBSITE_TOKEN: Sets a token for name changes in the future.
- All OPLOC* packets now have a new variant that reads 3 bytes for id.
- LOC_ADD_CHANGE_V4 which uses 3 bytes for id.

### Revision 241

#### Additions
- VARP_LONG: A way to send a 64 bit value to the client.
- UPDATE_TRADINGPOST_V2: Changed price to a long.
- UPDATE_STOCKMARKET_SLOT_V2: Changed price and completedGold to a long.
Furthermore, supports a section for extra info, but because the packet is
a fixed size, that extra info must always be empty.
- OBJUNLOCK_RESET: Originally intended for bronzeman mode, but it failed the polls.
The packet will likely be removed in the future. The packet clears existing
unlocked obj tracking.
- OBJUNLOCK_UPDATE: Originally intended for bronzeman mode, but it failed the polls.
The packet will likely be removed in the future. The packet tells the client which
objs to mark as unlocked.
- OBJ_CUSTOMISE_SPECIFIC_V2: Adds the ability to apply more than one
recolour or retexture, as well as the ability to set all triangles to a specific
colour.
- NPC body customisation V4: Adds support for recolouring all triangles of a
NPC's model to a specific colour.
- Player obj type customisation: Adds the ability to recolour/retexture up to 256 values,
up from 2. Additionally adds support for recolouring all triangles to a specific
colour.

#### Removals
- CAM_LOOKAT_V2
- CAM_MOVETO_ARC_V2
- CAM_MOVETO_CYCLES_V2
- CAM_MOVETO_V2
- CAM_ROTATETO_COORDINATE_V2
- NPC_INFO_LARGE_V5
- NPC_INFO_SMALL_V5
- OPNPC 1-5 V1
- OPLOC 1-5 V1
- OPOBJ 1-5 V1

### Revision 240

#### Additions
- A new serverprot with a size of -2 that has no handler in neither Java nor native.
- A new version of the spotanim extended info on players and NPCs. Each spotanim
now comes with a boolean for "loops", which tells the client to keep looping that
spotanim if the seq type of that spotanim allows looping.

#### Changes
- CLIENT_CHEAT packet now sends a byte after the cheat. The value is a constant
zero on Java.

### Revision 239

> [!NOTE]
> Four packets were renamed in a breaking manner with the release of
> 1.0.0-ALPHA-20260624.\
> These packets are:\
> PlayerAnimSpecific → AnimSpecific\
> CamLookAtEasedCoord → CamRotateToCoordinate\
> IfCrmViewClick → IfCrmViewOp\
> OculusLeave → ExitFreecam

#### Additions
- CAM_MOVETO_V3: Adds support for heightRelative boolean, which makes the height
variable relative to the previous move-to cam packet's height, rather than absolute.
- CAM_LOOKAT_V3: Adds support for heightRelative boolean, which makes the height
variable relative to the previous look-at cam packet's height, rather than absolute.
- CAM_MOVETO_CYCLES_V3: Adds support for heightRelative boolean, which makes the height
variable relative to the previous move-to cam packet's height, rather than absolute.
- CAM_ROTATETO_COORDINATE_V3: Adds support for heightRelative boolean, which makes the height
variable relative to the previous look-at cam packet's height, rather than absolute.
Additionally, adds support for trackTarget variable, which makes the client track
the specific coordinate if it happens to move in the client.
- CAM_MOVETO_ARC_V3: Adds support for heightRelative boolean, which makes the height
variable relative to the previous move-to cam packet's height, rather than absolute.
- CAM_LOOKAT_CYCLES: New variant of camera packets, similar to cam look-at, but
tweened linearly between coordinates.
- SCRIPTEDPROJ_ADD zone packet. This can only be transmitted as part of the
partial enclosed packet. It is a new variant of projectiles where the server can
supply a more precise start/end coordinate, and can adjust the path mid-flight,
as well as freeze it altogether and delete, if desired.
In the Java client, it is currently bugged to only
support a single scripted projectile, as all scripted projectiles share variables.
- SCRIPTEDPROJ_CHANGE zone packet. This can only be transmitted as part of the
partial enclosed packet. Used to modify the target, freeze the projectile,
or delete it mid-flight. In the Java client, it is currently bugged to only
support a single scripted projectile, as all scripted projectiles share variables.
- GROUP_FULL packet. Exact purpose is unknown at this stage, but it is likely
for the upcoming bingo feature. Allows the server to essentially transmit a
dynamic database table to the client.
- GROUP_VAR packet. Used to update the values of one or many group vars.
- GROUP_VAR_INT packet. Used to update the value of a single int-based var.
- GROUP_VAR_LONG packet. Used to update the value of a single long-based var.
- Player & NPC transparency extended info. Allows the server to modify the transparency
gradually on a given entity.
- Player & Npc freeze extended info. Freezes the given entity on-spot, pausing
any animation that might be ongoing.
- Npc body customisation V3 extended info. Adds support for turning a NPC into
a player by supplying the identkit, worn equipment, body type and colours.

### Revision 238

> [!IMPORTANT]
> Rebuild WorldEntity V4 now uses absolute zone coordinates in the provider
> interface.

#### Additions
- AMBIENCE_START packet. Loops an ambience sound effect indefinitely.
NOTE: Ambience sound effects are their own cache archive, not to be confused
with regular sound effects.
- AMBIENCE_STOP packet.
- CAM_UNLOCK packet. Uncaps the pitch min and max values of the camera.
- CAM_SKYBOX packet. Sets a skybox model at 0,0 coordinate. Currently only
works on native - java has not fully been wired up.
- CAM_TARGET_V4 packet. No longer takes world entity id with every type,
the client simply infers it based on context. Additionally now supports a
coordinate target.

#### Changes
- Face angle & face pathingentity have been merged into a single
extended info for players and NPCs. It now supports more properties,
and the ability to face a world entity.

#### Removals
- REBUILD_NORMAL_V2
- REBUILD_REGION_V1
- IF_SETMODEL_V1
- ZBUF
- OP{LOC,NPC,OBJ}1..5

### Revision 237

> [!IMPORTANT]
> Root/toplevel world id changed from -1 to 0 in this revision.
> Users must make sure their serverside code is using the new constant.
> If you relied on any of the ROOT_WORLD constants in classes such as
> WorldEntityInfo, you should be fine as-is.

#### Additions
- RESUME_P_LONGDIALOG added.
- RUNCLIENTSCRIPT supports `long` data type via 'Ï' char code.
- IF_SETMODEL_V2 added, supporting g4() for models.
- Obj customisation section in appearance extended info uses g4() for models.
- Hitmarks and headbars separated into two individual extended infos.
  - Hitmarks no longer support soaking.
  - Hitmarks now have a 'limit' property, defining the maximum number of hitmarks that can render at once. The default is 4, the upper limit is 20.
- NPC head and body customisation new variants that use g4() for models.
- OPLOC*_V2 packets, supporting subops.
- OPNPC*_V2 packets, supporting subops.
- OPOBJ*_V2 packets, supporting subops.
- REBUILD_NORMAL_V3 which removes XTEA support.
- REBUILD_REGION_V2 which removes XTEA support.
- REBUILD_WORLDENTITY_V2 which removes XTEA support.

#### Removals
- UPDATE_REBOOT_TIMER_V1
- SET_MAP_FLAG_V1
- CAM_MOVETO_V1
- CAM_LOOKAT_V1
- CAM_MOVETO_CYCLES_V1
- CAM_MOVETO_ARC_V1
- WORLDENTITY_INFO_V6

### Revision 236
Revision 236 brings a handful of new variants of existing packets.

New features:
- UPDATE_REBOOT_TIMER_V2
  - Adds a 'message' field to show alongside the update timer.

The below packets all went through the same change - they now take absolute
coordinates relative to root world (not active!), rather than the previous
relative-to-build-area coordinates. Furthermore, all these packets are now
obfuscated, unlike their V1 counterparts.
- SET_MAP_FLAG_V2
- CAM_MOVETO_V2
- CAM_LOOKAT_V2
- CAM_MOVETO_CYCLES_V2
- CAM_ROTATETO_COORDINATE_V2
- CAM_MOVETO_ARC_V2

Changes:
- WORLDENTITY_INFO_V7
  - Bitpacks the width and length of the world entity sent in the add block into one byte.
  - Extension info is now scrambled, bringing it in line with NPC and Player info packets.

### Revision 235
Revision 235 brings no protocol level changes.
However, as a small side note, OBJ packets are no longer limited to id 32767
in client.

> [!IMPORTANT]
> RSProt received a large-scale refactor in revision 235 and requires numerous
> breaking changes. Refer to the readme to see how to update it.

### Revision 234

#### Additions
- ZBUF - a server-to-client packet which enables or disables depth buffer in client.
- Worldentity info's extended info - sequence; allowing server to modify the
  currently playing animation of a worldentity at runtime.

#### Removals
- The following server prots have been removed (These packets can now only be sent as part of UPDATE_ZONE_PARTIAL_ENCLOSED_V2):
	- OBJ_ADD_V3
	- OBJ_DEL_V3
	- OBJ_COUNT_V2
	- OBJ_ENABLED_OPS
	- OBJ_CUSTOMISE
	- OBJ_UNCUSTOMISE
- WORLDENTITY_INFO_V5 was removed.

### Revision 233

#### Additions
- ACCOUNT_FLAGS - a server-to-client packet which sets flags for client to use.
- OPWORLDENTITY* - Adds interaction support with world entities, same as locs, npcs etc.

#### Changes
- WORLDENTITY_INFO_V6 - Adds support for extended info in world entities. Currently
  only the visible-ops flag is implemented.

### Revision 232

#### Additions
Revision 232 adds new variants of obj packets, ones which aren't zone-local,
instead transmitting the absolute, global coordinate. It is unclear at this
time whether these packets are _SPECIFIC variants, or intended as full
replacements to the existing zone packets. This will be determined when
revision 232 actually rolls out in the server.

The newly added packets:
- OBJ_ADD_SPECIFIC
- OBJ_DEL_SPECIFIC
- OBJ_COUNT_SPECIFIC
- OBJ_ENABLED_OPS_SPECIFIC
- OBJ_CUSTOMISE_SPECIFIC
- OBJ_UNCUSTOMISE_SPECIFIC

#### Changes
EVENT_MOUSE_CLICK packet was changed to be uniform between the Native and
Java clients. The old EVENT_NATIVE_MOUSE_CLICK packed is no longer in use,
and instead a new variant was created that will be used by both ends when
revision 232 rolls out in server.

#### Removals
A few now-unused packets were removed with this revision:
- IF_SET_EVENTS_V1
- IF_RESYNC_V1
- MAP_PROJANIM_V4
- PROJANIM_SPECIFIC_V4

Additionally, the face-coord NPC extended info is no longer utilized by
the client, and as such, has been removed from RSProt altogether as well.
Clients are expected to use the face-angle extended info instead, which
was first introduced in 231.

### Revision 231
Revision 231 comes with a handful of protocol changes.

#### Additions
Below is a list of additions to __server__ prots.
- PROJANIM_SPECIFIC_V5 - now supports the start and end coordinates as absolutes,
  meaning the packet is no longer limited to within a single world.
  Additionally, the packet no longer multiplies the heights by 4 in the client,
  giving finer precision to servers.
- IF_SETEVENTS_V2 - a new variant of IF_SETEVENTS, supporting up to 32 ifbuttons,
  up from the previous 10.
- IF_RESYNC_V2 - a new variant of IF_RESYNC that adds support for the expanded
  ifbuttons, just like IF_SETEVENTS_V2
- MAP_PROJANIM_V5 - a new variant of the regular MAP_PROJANIM_V4, supporting
  the end as an absolute coordinate, not relative to the start, allowing
  the projectile to be shot across-worlds.
  Additionally, the packet no longer multiplies the heights by 4 in the client,
  giving finer precision to servers.
  Unlike every other packet, this one does not come with a ServerProt instance,
  and can only be transmitted through UPDATE_ZONE_PARTIAL_ENCLOSED_V2.
- A new extended info block for NPC_INFO - face angle. The old face coord
  variant is still available for the time being, but is likely going to be removed
  in the future. The new face angle variant works nearly the same as for players,
  but comes with the 'instant' boolean property.

Below is a list of additions to __client__ prots.
- IF_BUTTONX - A new variant of IF_BUTTON(1-10) that sends the button id
  inside the packet. It now supports button ids 1 through 32.
- IF_SCRIPT_TRIGGER - A way of invoking a serverscript in the server, by the client.

#### Removals
- SET_ACTIVE_WORLD_V1


### Revision 230
Revision 230 was primarily a cleanup revision, with no new packets or changes
introduced.

#### Removals
- CLEAR_ENTITIES
- WORLDENTITY_INFO_V4

### Revision 229
Revision 229 brings the following changes:

#### Additions
1. SET_ACTIVE_WORLD_V2: A simplified variant of the original packet.
2. An unknown var-short packet: Good chance this is the removed
   WORLDENTITY_INFO_V3 packet, but it's hard to say with certainty.
   It is unused on both Java and C++ clients, and only reads g1()
   which it discards.

#### Removals
1. LOC_ADD_CHANGE_V2: Removed as revision 228 introduced the V3 variant
   which has been in use since then.
2. WORLDENTITY_INFO_V3: Removed since V4 has been in use starting with
   revision 227.

#### Changes
1. CAMERA_TARGET_V2 has now been migrated to V3, and structural changes
   have been done to the packet.
2. Login CRCs now transmit 23 CRCs instead of the previous 21.
   REMAINING_BETA_ARCHIVES has gone from opcode 20 to 32, as the client
   still needs to support last revision's variant.

### Revision 228
Revision 228 comes with very little changes, only introducing a single
new server packet. This revision does not delete any other packets, or
change almost anything else in the client, even outside of networking.

#### Additions
1. LOC_ADD_CHANGE_V3: A new variant of LOC_ADD_CHANGE_V2 that has support for
   server-provided minimenu ops. An example of this would be "Cut-down" on trees,
   allowing the server to change that to something completely dynamic.
   OldSchool RuneScape is no longer using the older packet, even if no option
   overrides are used.

### Revision 227
Revision 227 was mostly a clean-up revision, doing little overall changes.

#### Additions
1. An unknown client packet which is not used on native desktop nor java.
   This packet might be used in mobile, we do not know. It has a size of 1 byte.
2. PACKET_GROUP_START: A packet which lets the server tell the client to process
   a group of packets all in one client cycle after waiting for the packets to
   arrive completely. This packet has one flaw - it is limited to a maximum size of
   32767 bytes for the payload (sum of all the children, including their opcodes,
   sizes and payloads).
3. WORLDENTITY_INFO_V4: A new variant of world entity info, adding support
   for defining the offset for the ship model/center-point in fine client units.

#### Removals
1. WORLDENTITY_INFO_V1 (server)
2. WORLDENTITY_INFO_V2 (server)
3. NPC_INFO_SMALL_V4 (server)
4. NPC_INFO_LARGE_V5 (server)
5. PROJANIM_SPECIFIC_V2 (server)
6. PROJANIM_SPECIFIC_V3 (server)
7. UPDATE_FRIENDCHAT_CHANNEL_FULL_V1 (server)
8. UPDATE_STAT_V1 (server)
9. CAM_TARGET_V1 (server)
10. UPDATE_PLAYER_MODEL_V1 (client)
11. EXAMINE_OBJ_V1 (client)


### Revision 226
Revision 226 was a relatively large protocol change, adding many new
server prot variants, and one extra client prot. In this revision, we also migrated
from the `_OLD` naming scheme to `_V*` versioning scheme, to better reflect
on what Jagex uses.

#### Additions

##### Client Prots
1. SET_HEADING: used to inform the server of the direction in
   which a world entity is supposed to move, if in the heading interaction mode.

#### Server Prots
1. SET_INTERACTION_MODE: Used to change the tile and entity interaction modes
   in the client, which allows one to disable all clicks, allow walking or
   selecting a ship's heading. Additionally, allows one to disable interactions
   with any entities (or go in examine-only mode).
2. RESET_INTERACTION_MODE: Undoes the effects of SET_INTERACTION_MODE.
3. WORLDENTITY_INFO_V3: A new variant of worldentity info which reads the coord
   as coord fine, rather than coord grid. This allows server to define sub-tile
   precision of where a worldentity is supposed to be or go to.
4. NPC_INFO_SMALL_V5: A new variant which uses 6 bits for small NPC info,
   rather than the previous 5 when adding new NPCs to high resolution view.
   This was intended to increase the render distance for the wilderness world
   boss that was supposed to come. A new LARGE variant of this packet exists
   also, but that is unchanged compared to the V4 variant.
5. OBJ_CUSTOMISE zone prot, allowing the server to change the colours,
   textures and model of an item on the ground.
6. OBJ_UNCUSTOMISE zone prot, resetting any customisations done to an item
   on the ground.

### Revision 225
Revision 225 brought a small-scale refactoring to the player info packet,
reducing it back to a single instance rather than one per worldentity.
This means slight changes in the API, but overall the differences are miniscule.
These changes bring significant performance improvements over the past 3
revisions, though.

#### Additions
1. A new server prot for PROJANIM_SPECIFIC_V4, which now includes the source index
   property. The old ones are now deprecated.
2. A new server prot for WORLDENTITY_INFO_V2, which has a new byte addition
   for the current height level of the world entity, allowing it to teleport up
   and down.
3. EVENT_NATIVE_MOUSE_MOVE packet has been restored, and comes with a small
   change - it now includes information about a recently pressed mouse button.

### Revision 224
Revision 224 saw the introduction of submenus in interfaces, as well as
more diversity changes.

#### Additions
Two client-to-server packets, and one server-to-client packet was introduced.
1. UPDATE_PLAYER_MODEL
2. IF_SUBOP
3. UNKNOWN

The update player model is a newer 224-specific variant of the previous
UPDATE_PLAYER_MODEL, which was renamed to UPDATE_PLAYER_MODEL_OLD.
Neither of these packets is actually in use. The new addition is also riddled
with bugs: In the C++ client, the revision check if >= 24 rather than >= 224,
and the size defined for this packet is 26, when the sum of the payload only
adds up to 20 bytes. As this packet is completely bugged, no variant of this
was implemented in RSProt in the current stage.

The unknown packet, while sent and available in the java client, is currently
unidentified. Only empty strings are ever sent in it, and the property only
gets passed to a clientscript instruction. There are no clientscripts that
would use this property right now. Due to the lack of information surrounding
this packet right now, the packet will not be implemented yet. Once we know
what it is for, support will be added retroactively.

### Revision 223
Not many changes occurred in revision 223 - four new packets were introduced,
one of which is an updated variant of an older one.

#### Deprecations
CAM_TARGET_OLD has been deprecated. This class was previously called CAM_TARGET,
but Jagex has introduced a new variant of this that supports passing in the
index of the player to focus on when on a world entity. Previously, you could
only focus on a world entity itself.

#### Additions
Three brand-new packets were added:
1. HIDENPCOPS
2. HIDEOBJOPS
3. HIDELOCOPS

All these packets will hide right-click options 1-5 on any of the respective
elements. The examine option, if present, will still render, however.
The intended purpose here is to make moving on a ship more convenient,
as mis-clicks on random things are quite easy to occur while at the wheel of
a ship.

### Revision 222
In revision 222, Jagex released the first prototype of the tech used for sailing.
As such, quite significant changes were done to player and NPC info packets.

#### Packets
A total of 6 new packets were introduced with revision 222, in the server to
client direction. No other changes were performed to other packets in either
direction.
- CAM_TARGET: This packet can be used to focus the camera on any player,
  NPC or world entity in the root world. It will only work on entities which
  are visible to the local player, and will fall back to the local player
  in the root world if the respective entity cannot be found.
- CLEAR_ENTITIES: A packet which can be used to destroy a new world entity
  in the client's perspective, removing any NPCs and nested world entities
  as a result of it.
- SET_ACTIVE_WORLD_V1: Marks a specific world active, meaning the updates which
  rely on the active world that follow will be applied to this world.
- SET_NPC_UPDATE_ORIGIN: Sets the origin point for the next NPC info that
  will follow. As of this revision, NPC info is no longer attached to the relative
  position of the local player - instead it must be transmitted via the origin
  point. This coordinate should point to the local player coordinate in the build
  area for root world updates - it needs to be different for world entities, though.
- WORLDENTITY_INFO_V1: A new info protocol used to keep track of any world entities
  for a given player. This packet is quite similar to player and NPC info,
  except it does not have any extended info support.
- REBUILD_WORLDENTITY_V1: A packet to draw an instance into the build area of
  the player, effectively rendering a specific world entity to the player.
