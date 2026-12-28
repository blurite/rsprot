package net.rsprot.protocol.game.outgoing.info

import net.rsprot.protocol.common.client.OldSchoolClientType
import net.rsprot.protocol.game.outgoing.info.npcinfo.NpcInfoProtocol
import net.rsprot.protocol.game.outgoing.info.playerinfo.PlayerInfoProtocol
import net.rsprot.protocol.game.outgoing.info.worldentityinfo.WorldEntityProtocol
import net.rsprot.protocol.internal.checkCommunicationThread
import net.rsprot.protocol.update.UpdateBackend

/**
 * A combination class for the three info protocols, making it easier for servers
 * to consume and keep everything up to date.
 */
public class InfoProtocols(
    public val playerInfoProtocol: PlayerInfoProtocol,
    public val npcInfoProtocol: NpcInfoProtocol,
    public val worldEntityInfoProtocol: WorldEntityProtocol,
) {
    private val profile = System.getenv("RSPROT_PROFILE") != null
    private val resident by lazy { ResidentUpdates() }

    @JvmField
    internal var residentTicks: Long = 0

    @JvmField
    internal var residentPlayerOnlyTicks: Long = 0

    private var sharedBytes = 0L
    private val stable by lazy { StablePackets() }

    @JvmField
    internal var assembledTicks: Long = 0

    @JvmField
    internal var assembledObservers: Long = 0

    @JvmField
    internal var uploadedBytes: Long = 0

    /**
     * Allocates a combination info object allowing the server to communicate through a single
     * means, rather than each one individually.
     * @param idx the index of the player that is allocating the infos.
     * @param oldSchoolClientType the client type used by the player.
     */
    public fun alloc(
        idx: Int,
        oldSchoolClientType: OldSchoolClientType,
    ): Infos {
        checkCommunicationThread()
        val worldEntityInfo = worldEntityInfoProtocol.alloc(idx, oldSchoolClientType)
        return Infos(
            playerInfoProtocol.alloc(idx, oldSchoolClientType, worldEntityInfo),
            npcInfoProtocol.alloc(idx, oldSchoolClientType, worldEntityInfo),
            worldEntityInfo,
        )
    }

    /**
     * Deallocates the provided info object.
     * @param infos the infos previously allocated.
     */
    public fun dealloc(infos: Infos) {
        playerInfoProtocol.dealloc(infos.playerInfo)
        npcInfoProtocol.dealloc(infos.npcInfo)
        worldEntityInfoProtocol.dealloc(infos.worldEntityInfo)
    }

    /**
     * Performs a full update across world entity info, player info and npc info,
     * in the provided order.
     */
    public fun update() {
        val start = if (profile) System.nanoTime() else 0L
        worldEntityInfoProtocol.update()
        val world = if (profile) System.nanoTime() else 0L
        if (UpdateBackend.selected != UpdateBackend.CPU && playerInfoProtocol.playerCount >= 64 &&
            resident.update(playerInfoProtocol, npcInfoProtocol, worldEntityInfoProtocol.hasActiveWorlds)
        ) {
            if (UpdateBackend.selected == UpdateBackend.GPU) uploadedBytes += resident.uploadBytes
            if (resident.playersOnly) {
                // Arbitrary callbacks can read this tick's player lists. Preserve that
                // ordering and let NPC info synchronize all per-world packet streams.
                residentPlayerOnlyTicks++
                playerInfoProtocol.finishUpdate(precomputed = true, rendered = true)
                npcInfoProtocol.update()
                return
            }
            residentTicks++
            assembledTicks++
            assembledObservers += resident.playerCount
            val publish = if (profile) System.nanoTime() else 0L
            playerInfoProtocol.finishUpdate(precomputed = true, rendered = true)
            val players = if (profile) System.nanoTime() else 0L
            npcInfoProtocol.finishUpdate(precomputed = true, rendered = true, resident = true)
            if (profile) {
                val finish = System.nanoTime()
                val ready = resident.ready
                val complete = resident.complete
                System.err.println(
                    "host,${world - start},${ready - world},${complete - ready},${publish - complete}," +
                        "${players - publish},${finish - players}," +
                        "${resident.playerStageNanos},${resident.npcStageNanos}," +
                        "${resident.playerPublishNanos},${resident.npcPublishNanos}",
                )
            }
            return
        }
        // A custom NPC filter may inspect the player state just published by this tick.
        if (npcInfoProtocol.hasCustomFilter) {
            playerInfoProtocol.update()
            npcInfoProtocol.update()
            return
        }
        playerInfoProtocol.prepareUpdate()
        npcInfoProtocol.prepareUpdate()
        val matched =
            playerInfoProtocol.playerCount >= 64 && !worldEntityInfoProtocol.hasActiveWorlds &&
                stable.matches(playerInfoProtocol, npcInfoProtocol)
        if (!matched) {
            putBitcodes()
            playerInfoProtocol.finishUpdate()
            npcInfoProtocol.finishUpdate()
            return
        }

        // Resolve membership changes before precomputing masks. A newly observed
        // NPC may need blocks which an unobserved NPC would never generate.
        val partial = stable.selectedCount != playerInfoProtocol.playerCount
        if (partial) putBitcodes(stable.selected)
        playerInfoProtocol.prepareExtendedInfo()
        npcInfoProtocol.prepareExtendedInfo()
        val rendered = stable.render(playerInfoProtocol, npcInfoProtocol)
        if (rendered) {
            assembledTicks++
            assembledObservers += stable.selectedCount
            uploadedBytes += stable.uploadBytes - sharedBytes
            sharedBytes = stable.uploadBytes
        } else {
            // An oversized template or packet invalidates only the unpublished rows.
            putBitcodes(stable.selected, true)
        }
        if (partial || !rendered) {
            val skip = if (rendered) stable.selected else null
            playerInfoProtocol.putExtendedInfo(skip)
            npcInfoProtocol.putExtendedInfo(skip)
        }
        playerInfoProtocol.finishUpdate(precomputed = true, rendered = true)
        npcInfoProtocol.finishUpdate(precomputed = true, rendered = true)
    }

    private fun putBitcodes(
        selected: BooleanArray? = null,
        include: Boolean = false,
    ) {
        val batch = playerInfoProtocol.batch
        try {
            playerInfoProtocol.putBitcodes(batch, selected, include)
            npcInfoProtocol.putBitcodes(batch, selected, include)
            batch.finish()
        } finally {
            batch.discard()
        }
    }
}
