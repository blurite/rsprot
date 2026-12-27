package net.rsprot.protocol.update

import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.ThreadPoolExecutor

/** Keep a few chunks per worker, rather than creating a Future for every observer in every phase. */
public object UpdateJobs {
    public fun execute(
        executor: ExecutorService,
        jobs: List<Callable<Unit>>,
    ) {
        if (jobs.isEmpty()) return
        val workers =
            when (executor) {
                is ForkJoinPool -> executor.parallelism
                is ThreadPoolExecutor -> executor.corePoolSize
                else -> 0
            }
        if (workers <= 0 || jobs.size / 8 <= workers) {
            for (future in executor.invokeAll(jobs)) future.get()
            return
        }
        val stride = (jobs.size - 1) / (workers * 4) + 1
        val chunks =
            (jobs.indices step stride).map { start ->
                Callable {
                    val end = minOf(start + stride, jobs.size)
                    for (i in start until end) jobs[i].call()
                }
            }
        for (future in executor.invokeAll(chunks)) future.get()
    }
}
