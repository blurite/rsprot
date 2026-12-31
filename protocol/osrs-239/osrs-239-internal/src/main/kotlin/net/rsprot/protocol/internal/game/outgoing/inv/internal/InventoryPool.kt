package net.rsprot.protocol.internal.game.outgoing.inv.internal

import org.apache.commons.pool2.BaseObjectPool
import org.apache.commons.pool2.ObjectPool

/**
 * Only idle inventories are retained. Dropping a message before it reaches a session
 * must leave its backing array eligible for garbage collection.
 */
public data object InventoryPool {
    private const val MAX_IDLE = 256

    // Maximum number of objects within the 40 KB packet limit at seven bytes per object.
    private const val CAPACITY = 5713

    public val pool: ObjectPool<Inventory> =
        object : BaseObjectPool<Inventory>() {
            private val idle = ArrayDeque<Inventory>(MAX_IDLE)

            // Counts unmatched borrows, including any abandoned by the caller.
            private var active = 0

            @Synchronized
            override fun borrowObject(): Inventory {
                assertOpen()
                val inventory = idle.removeLastOrNull() ?: Inventory(CAPACITY)
                inventory.borrowed = true
                active++
                return inventory
            }

            @Synchronized
            override fun returnObject(obj: Inventory) {
                invalidateObject(obj)
                if (!isClosed && idle.size < MAX_IDLE) {
                    obj.clear()
                    idle.addLast(obj)
                }
            }

            @Synchronized
            override fun invalidateObject(obj: Inventory) {
                check(obj.borrowed) { "Inventory is not checked out." }
                obj.borrowed = false
                active--
            }

            @Synchronized
            override fun addObject() {
                assertOpen()
                if (idle.size < MAX_IDLE) {
                    idle.addLast(Inventory(CAPACITY))
                }
            }

            @Synchronized
            override fun getNumIdle(): Int = idle.size

            @Synchronized
            override fun getNumActive(): Int = active

            @Synchronized
            override fun clear(): Unit = idle.clear()

            @Synchronized
            override fun close() {
                super.close()
                clear()
            }
        }

    /**
     * Borrows an inventory and returns it to the pool if [initialize] throws.
     */
    public inline fun borrowInventory(crossinline initialize: (InventoryLease) -> Unit): InventoryLease {
        val inventory = pool.borrowObject()
        val lease = InventoryLease(inventory)
        try {
            initialize(lease)
            return lease
        } catch (failure: Throwable) {
            try {
                lease.close()
            } catch (releaseFailure: Throwable) {
                failure.addSuppressed(releaseFailure)
            }
            throw failure
        }
    }
}
