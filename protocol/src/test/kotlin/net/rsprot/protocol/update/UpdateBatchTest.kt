package net.rsprot.protocol.update

import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import net.rsprot.buffer.bitbuffer.BitBuf
import net.rsprot.buffer.bitbuffer.UnsafeLongBackedBitBuf
import net.rsprot.buffer.bitbuffer.toBitBuf
import org.junit.jupiter.api.Test
import java.util.concurrent.Executors
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UpdateBatchTest {
    @Test
    fun `unaligned fields and four pass boundaries match both stock writers`() {
        val batch = UpdateBatch()
        for (direct in listOf(true, false)) {
            repeat(100) { seed ->
                val expected = allocate(direct)
                val actual = allocate(direct)
                try {
                    fields(expected.toBitBuf(), seed)
                    fields(batch.writer(actual), seed)
                    batch.finish()
                    assertContentEquals(ByteBufUtil.getBytes(expected), ByteBufUtil.getBytes(actual))
                } finally {
                    expected.release()
                    actual.release()
                }
            }
        }
    }

    @Test
    fun `streams longer than a shared memory window and concurrent workers keep packet order`() {
        val batch = UpdateBatch()
        val packets = List(32) { allocate(it % 2 == 0) }
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures =
                packets.mapIndexed { index, packet ->
                    pool.submit { fields(batch.writer(packet), index, 12000) }
                }
            futures.forEach { it.get() }
            batch.finish()
            for ((index, packet) in packets.withIndex()) {
                val reference = allocate(false)
                try {
                    fields(reference.toBitBuf(), index, 12000)
                    assertContentEquals(ByteBufUtil.getBytes(reference), ByteBufUtil.getBytes(packet))
                } finally {
                    reference.release()
                }
            }
        } finally {
            pool.shutdown()
            packets.forEach { it.release() }
        }
    }

    @Test
    fun `a custom encoder can read and backpatch a partial field`() {
        val batch = UpdateBatch()
        val packet = Unpooled.buffer(32)
        try {
            batch.writer(packet).use {
                it.pBits(6, 15)
                it.pBits(32, -1)
                assertEquals(15, it.gBits(6))
                it.readerIndex(0)
                it.writerIndex(0)
                it.pBits(6, 10)
                it.writerIndex(38)
                it.pBits(2, 1)
            }
            batch.finish()
            assertEquals("2bfffffffd", ByteBufUtil.hexDump(packet))
        } finally {
            packet.release()
        }
    }

    @Test
    fun `recycled NPC ids do not leak between worlds or priorities`() {
        val membership = NpcMembership.current()
        membership.begin()
        membership.retain(65534)
        assertTrue(membership.contains(65534))
        membership.select(intArrayOf(65534), 1, false)
        assertTrue(membership.selected(65534, false))
        assertFalse(membership.selected(65534, true))
        membership.begin()
        assertFalse(membership.selected(65534, false))
        assertFalse(membership.contains(65534))
    }

    @Test
    fun `coarse changes are mandatory and table collisions cannot lose candidates`() {
        val candidates = PlayerCandidates()
        val words = LongArray(32)
        candidates.add(2047, 0, 0, 0)
        candidates.add(65, 32, 31, 0)
        candidates.requireIndex(128)
        candidates.query(31, 31, 0, 32, words)
        assertTrue(words[31] < 0)
        assertTrue(words[1] and 2L != 0L)
        assertTrue(words[2] and 1L != 0L)
        candidates.clear()
        candidates.query(31, 31, 0, 32, words)
        assertTrue(words.all { it == 0L })
        candidates.query(31, 31, 0, Int.MAX_VALUE, words)
        assertTrue(words.all { it == -1L })
    }

    private fun allocate(direct: Boolean): ByteBuf {
        val buffer = if (direct) Unpooled.directBuffer(40000) else Unpooled.buffer(40000)
        return buffer.writeByte(0x5A)
    }

    private fun fields(
        writer: BitBuf,
        seed: Int,
        size: Int = 300,
    ) {
        val random = Random(seed)
        val movement = UnsafeLongBackedBitBuf()
        movement.pBits(10, 231)
        movement.pBits(32, -2)
        writer.use {
            repeat(size) {
                writer.pBits(random.nextInt(1, 33), random.nextInt())
            }
        }
        writer.use { }
        writer.use { it.pBits(movement) }
        writer.use { it.pBits(3, seed) }
    }
}
