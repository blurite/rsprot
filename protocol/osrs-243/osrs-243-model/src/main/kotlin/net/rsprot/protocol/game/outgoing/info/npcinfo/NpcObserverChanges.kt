package net.rsprot.protocol.game.outgoing.info.npcinfo

/**
 * Reduce the GPU's per-viewer deltas into one add/remove mask per NPC per
 * 64 consecutive viewers. Flush before moving to another observer word.
 */
internal class NpcObserverChanges {
    private val added = LongArray(65536)
    private val removed = LongArray(65536)
    private val touched = IntArray(64 * 149 * 2)
    private var size = 0

    fun record(
        id: Int,
        viewer: Int,
        visible: Boolean,
    ) {
        if (added[id] or removed[id] == 0L) touched[size++] = id
        val changes = if (visible) added else removed
        changes[id] = changes[id] or (1L shl viewer)
    }

    fun flush(
        repository: NpcAvatarRepository,
        word: Int,
    ) {
        for (i in 0 until size) {
            val id = touched[i]
            val npc = repository.getOrNull(id)
            if (npc != null) {
                // The old generation's tracker was reset when the slot was reused.
                val allocated = npc.details.allocateCycle == NpcInfoProtocol.cycleCount
                npc.publishObservers(word, added[id], if (allocated) 0L else removed[id])
            }
            added[id] = 0L
            removed[id] = 0L
        }
        size = 0
    }
}
