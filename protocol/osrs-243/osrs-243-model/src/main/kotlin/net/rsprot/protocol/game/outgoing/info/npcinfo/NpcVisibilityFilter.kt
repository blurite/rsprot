package net.rsprot.protocol.game.outgoing.info.npcinfo

import net.rsprot.protocol.internal.checkCommunicationThread

/**
 * A visibility filter for servers which already know which viewers must not see
 * an NPC. Pass this to the usual [NpcInfoProtocol] filter parameter. Apply
 * changes on the communication thread before updating. Unlike a callback this
 * can be evaluated directly on the GPU. Normal range and specific checks still apply.
 *
 * Entries belong to indices. Call [clearNpc] and [clearPlayer] before reusing slots.
 */
public class NpcVisibilityFilter : NpcAvatarFilter {
    private val hidden = arrayOfNulls<LongArray>(65535)
    private val revisions = LongArray(hidden.size)
    internal var revision: Long = 0
        private set

    public fun setHidden(
        playerIndex: Int,
        npcIndex: Int,
        value: Boolean,
    ) {
        checkCommunicationThread()
        require(playerIndex in 1..2047 && npcIndex in hidden.indices)
        val row = hidden[npcIndex] ?: if (value) LongArray(32).also { hidden[npcIndex] = it } else return
        val word = playerIndex ushr 6
        val bit = 1L shl playerIndex
        if ((row[word] and bit != 0L) == value) return
        row[word] = row[word] xor bit
        revisions[npcIndex] = ++revision
    }

    public fun clearNpc(npcIndex: Int) {
        checkCommunicationThread()
        if (hidden[npcIndex] == null) return
        hidden[npcIndex] = null
        revisions[npcIndex] = ++revision
    }

    public fun clearPlayer(playerIndex: Int) {
        checkCommunicationThread()
        require(playerIndex in 1..2047)
        for (i in hidden.indices) if (!accept(playerIndex, i)) setHidden(playerIndex, i, false)
    }

    override fun accept(
        playerIndex: Int,
        npcIndex: Int,
    ): Boolean {
        val row = hidden[npcIndex] ?: return true
        return (row[playerIndex ushr 6] and (1L shl playerIndex)) == 0L
    }

    internal fun markChanges(
        since: Long,
        changes: NpcChanges,
    ) {
        if (since == revision) return
        for (i in revisions.indices) if (revisions[i] > since) changes.dirty.set(i)
    }

    internal fun exclusions(npcIndex: Int): LongArray? = hidden[npcIndex]
}
