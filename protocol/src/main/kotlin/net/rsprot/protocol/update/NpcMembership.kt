package net.rsprot.protocol.update

/**
 * Scratch scoped to one NPC computation on one protocol worker. Each world starts a new
 * generation so a recycled index cannot inherit another world's selection or priority.
 */
public class NpcMembership private constructor() {
    private val entries = IntArray(65536)
    private var generation = 0

    public fun begin() {
        generation += 8
        if (generation == 0) {
            entries.fill(0)
            generation = 8
        }
    }

    public fun retain(index: Int) {
        entries[index] = generation or 1
    }

    public fun contains(index: Int): Boolean = entries[index] == (generation or 1)

    public fun select(
        indices: IntArray,
        size: Int,
        normal: Boolean,
    ) {
        val mask = if (normal) 2 else 4
        for (i in 0 until size) {
            val index = indices[i]
            val value = entries[index]
            entries[index] = (if (value and -8 == generation) value else generation) or mask
        }
    }

    public fun selected(
        index: Int,
        normal: Boolean,
    ): Boolean {
        val value = entries[index]
        val mask = if (normal) 2 else 4
        return value and -8 == generation && value and mask != 0
    }

    public companion object {
        private val local = ThreadLocal.withInitial { NpcMembership() }

        public fun current(): NpcMembership = local.get()
    }
}
