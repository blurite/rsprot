package net.rsprot.protocol.update

import org.junit.jupiter.api.Test
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicIntegerArray
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UpdateJobsTest {
    @Test
    fun `batched workers execute the tail exactly once and propagate errors`() {
        val executor = Executors.newFixedThreadPool(3)
        try {
            for (size in listOf(0, 1, 24, 25, 65, 2047)) {
                val counts = AtomicIntegerArray(size)
                UpdateJobs.execute(
                    executor,
                    List(size) { i ->
                        Callable {
                            counts.incrementAndGet(i)
                            Unit
                        }
                    },
                )
                repeat(size) { assertEquals(1, counts[it]) }
            }
            assertFailsWith<ExecutionException> {
                UpdateJobs.execute(executor, List(100) { i -> Callable { check(i != 37) } })
            }
        } finally {
            executor.shutdown()
        }
    }
}
