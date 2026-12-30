package net.rsprot.protocol.internal.game.outgoing.inv.internal

import java.lang.invoke.MethodHandles
import java.lang.invoke.VarHandle

/**
 * Owns one borrow of an [Inventory]. Closing an old lease has no effect on a later borrow.
 * The owner must finish accessing the inventory before closing the lease.
 */
public class InventoryLease
    @PublishedApi
    internal constructor(inventory: Inventory) : AutoCloseable {
        @Volatile
        private var inventory: Inventory? = inventory

        public val count: Int
            get() = inventory?.count ?: 0

        private fun current(): Inventory = checkNotNull(inventory) { "Inventory lease has been closed." }

        public fun add(obj: Long): Unit = current().add(obj)

        public operator fun get(slot: Int): Long = current()[slot]

        override fun close() {
            val closed: Inventory? = null
            val inventory = INVENTORY.getAndSet(this, closed) as Inventory? ?: return
            inventory.clear()
            InventoryPool.pool.returnObject(inventory)
        }

        private companion object {
            private val INVENTORY: VarHandle =
                MethodHandles.lookup().findVarHandle(InventoryLease::class.java, "inventory", Inventory::class.java)
        }
    }
