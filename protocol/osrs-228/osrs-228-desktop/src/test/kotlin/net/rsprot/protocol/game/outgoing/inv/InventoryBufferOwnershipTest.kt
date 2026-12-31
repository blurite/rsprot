package net.rsprot.protocol.game.outgoing.inv

import net.rsprot.protocol.common.game.outgoing.inv.InventoryObject
import net.rsprot.protocol.internal.game.outgoing.inv.internal.InventoryPool
import net.rsprot.protocol.message.OutgoingGameMessage
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class InventoryBufferOwnershipTest {
    @ParameterizedTest
    @EnumSource(UpdateType::class)
    fun `discarding an inventory update returns its buffer once`(type: UpdateType) {
        val pool = InventoryPool.pool
        val active = pool.numActive
        val message = type.createMessage()

        assertEquals(active + 1, pool.numActive)
        message.safeRelease()
        message.safeRelease()
        assertEquals(active, pool.numActive)
    }

    @Test
    fun `closing an old lease does not clear a borrowed inventory`() {
        val obj = InventoryObject.pack(42, 1)
        val lease =
            InventoryPool.borrowInventory {
                it.add(obj)
                it.add(obj)
            }
        lease.close()

        InventoryPool.borrowInventory { it.add(obj) }.use { next ->
            lease.close()
            assertFailsWith<IllegalStateException> { lease[0] }
            assertFailsWith<IllegalStateException> { lease.add(obj) }
            assertFailsWith<IndexOutOfBoundsException> { next[1] }
            assertEquals(1, next.count)
            assertEquals(obj, next[0])
        }
    }

    @Test
    fun `only idle inventories are capped and duplicate returns are rejected`() {
        val pool = InventoryPool.pool
        val active = pool.numActive
        val buffers = List(257) { pool.borrowObject() }
        assertEquals(active + buffers.size, pool.numActive)
        buffers.forEach(pool::returnObject)
        assertFailsWith<IllegalStateException> { pool.returnObject(buffers.first()) }
        assertEquals(active, pool.numActive)
        assertEquals(256, pool.numIdle)
        pool.clear()
    }

    @ParameterizedTest
    @EnumSource(UpdateType::class)
    fun `a failing obj provider returns its inventory buffer`(type: UpdateType) {
        val pool = InventoryPool.pool
        val active = pool.numActive

        assertFailsWith<IllegalStateException> {
            type.createMessage { error("Failed to provide obj") }
        }
        assertEquals(active, pool.numActive)
    }

    @Test
    fun `an invalid combined id does not borrow an inventory buffer`() {
        val pool = InventoryPool.pool
        val active = pool.numActive

        assertFailsWith<IllegalArgumentException> {
            UpdateInvFull(1, 1, 1) { InventoryObject.pack(42, 1) }
        }
        assertEquals(active, pool.numActive)
    }

    enum class UpdateType {
        FULL,
        PARTIAL,
        ;

        fun createMessage(provide: () -> Long = { InventoryObject.pack(42, 1) }): OutgoingGameMessage =
            when (this) {
                FULL -> UpdateInvFull(1, 1) { provide() }
                PARTIAL ->
                    UpdateInvPartial(
                        1,
                        object : UpdateInvPartial.IndexedObjectProvider(listOf(0).iterator()) {
                            override fun provide(slot: Int): Long = provide()
                        },
                    )
            }
    }
}
