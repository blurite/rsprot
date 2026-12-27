package net.rsprot.protocol.game.outgoing.info.worker

import net.rsprot.protocol.update.UpdateBackend
import net.rsprot.protocol.update.UpdateJobs
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.ForkJoinPool

/**
 * The default protocol worker, utilizing the calling thread
 * if there are less than [asynchronousThreshold] callables to execute.
 * Otherwise, utilizes the [executorService] to process the callables in parallel.
 */
public class DefaultProtocolWorker(
    private val asynchronousThreshold: Int,
    private val executorService: ExecutorService,
) : ProtocolWorker {
    /**
     * A default implementation that switches to parallel processing using [ForkJoinPool]
     * if there are at least `coreCount * 4` callables to execute.
     * GPU updating stays on the calling thread unless an explicit worker is supplied.
     */
    public constructor() : this(
        if (UpdateBackend.selected == UpdateBackend.GPU) {
            Int.MAX_VALUE
        } else {
            Runtime.getRuntime().availableProcessors() * 4
        },
        ForkJoinPool.commonPool(),
    )

    override fun execute(callables: List<Callable<Unit>>) {
        execute(callables, callables.size)
    }

    internal fun execute(
        callables: List<Callable<Unit>>,
        observers: Int,
    ) {
        if (observers < asynchronousThreshold) {
            for (callable in callables) {
                callable.call()
            }
        } else {
            UpdateJobs.execute(executorService, callables)
        }
    }
}
