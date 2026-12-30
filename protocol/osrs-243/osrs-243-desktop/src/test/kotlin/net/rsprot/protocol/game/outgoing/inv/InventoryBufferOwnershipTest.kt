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
