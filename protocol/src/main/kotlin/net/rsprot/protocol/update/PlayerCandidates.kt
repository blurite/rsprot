package net.rsprot.protocol.update

/**
 * Conservative broad phase for 2048 player slots. Hash collisions only add candidates.
 * World-entity targets and coarse movement (including logouts) are always considered.
 * The revision's own visibility test still decides each promotion.
 */
public class PlayerCandidates {
    private val cells = Array(1024) { LongArray(32) }
    private val occupied = BooleanArray(cells.size)
    private val touched = IntArray(cells.size)
    private var count = 0
    private val required = LongArray(32)

    public fun clear() {
        for (i in 0 until count) {
            val cell = touched[i]
            cells[cell].fill(0)
            occupied[cell] = false
        }
        count = 0
        required.fill(0)
    }

    private fun cell(
        x: Int,
        z: Int,
        level: Int,
    ): Int = (x * 31 + z + level * 257) and (cells.size - 1)

    public fun requireIndex(index: Int) {
        val word = index ushr 6
        required[word] = required[word] or (1L shl index)
    }

    public fun add(
        index: Int,
        x: Int,
        z: Int,
        level: Int,
    ) {
        val cell = cell(x ushr 5, z ushr 5, level)
        if (!occupied[cell]) {
            occupied[cell] = true
            touched[count++] = cell
        }
        val bits = cells[cell]
        val word = index ushr 6
        bits[word] = bits[word] or (1L shl index)
    }

    public fun query(
        x: Int,
        z: Int,
        level: Int,
        radius: Int,
        result: LongArray,
    ) {
        // Projected worlds and unbounded views require the full visibility predicate.
        if (radius !in 0..32) {
            result.fill(-1L)
            return
        }
        required.copyInto(result)
        for (cx in ((x - radius) shr 5)..((x + radius) shr 5)) {
            for (cz in ((z - radius) shr 5)..((z + radius) shr 5)) {
                val cell = cell(cx, cz, level)
                if (!occupied[cell]) continue
                val bits = cells[cell]
                for (i in bits.indices) {
                    result[i] = result[i] or bits[i]
                }
            }
        }
    }
}
