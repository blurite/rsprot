package net.rsprot.protocol.game.outgoing.info

import io.netty.buffer.UnpooledByteBufAllocator
import net.rsprot.protocol.internal.RSProtFlags
import kotlin.test.assertEquals

internal fun drainInfoPacketRecycler(update: () -> Unit) {
    // With no observers left, empty ticks let the recycler expire unclaimed packets.
    repeat(RSProtFlags.byteBufRecyclerCycleThreshold + 1) {
        update()
    }
}

internal fun UnpooledByteBufAllocator.assertAllBuffersReleased() {
    val metric = metric()
    assertEquals(0L, metric.usedHeapMemory() + metric.usedDirectMemory(), "Unreleased info buffer bytes")
}
