package io.putdotio.android.settings

import java.io.Closeable
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class SingleActiveJobStep<S, F>(
    val state: S,
    val effect: F?,
    val consumed: Boolean,
)

internal class SingleActiveJobController<S, E, F>(
    parentScope: CoroutineScope,
    initial: SingleActiveJobStep<S, F>,
    private val reduce: (S, E) -> SingleActiveJobStep<S, F>,
    private val execute: suspend (F) -> E,
    private val hasRequest: (S, F) -> Boolean,
    private val unexpectedFailure: (F, Exception) -> E,
) : Closeable {
    private val lock = Any()
    private val controllerJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val controllerScope = CoroutineScope(parentScope.coroutineContext + controllerJob)
    private val mutableState = MutableStateFlow(initial.state)
    private var activeJob: Job? = null
    private var closed = false

    val state: StateFlow<S> = mutableState.asStateFlow()

    init {
        initial.effect?.let(::launchEffect)
    }

    fun dispatch(event: E): Boolean {
        val transition =
            synchronized(lock) {
                if (closed || !controllerJob.isActive) return false
                reduce(mutableState.value, event).also {
                    mutableState.value = it.state
                }
            }
        transition.effect?.let(::launchEffect)
        return transition.consumed
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            activeJob = null
        }
        controllerScope.cancel()
    }

    // This controller boundary contains repository implementations that escape the declared result contract.
    @Suppress("TooGenericExceptionCaught")
    private fun launchEffect(effect: F) {
        val job =
            controllerScope.launch(start = CoroutineStart.LAZY) {
                val event =
                    try {
                        execute(effect)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (unexpected: Exception) {
                        unexpectedFailure(effect, unexpected)
                    }
                releaseActiveJob(coroutineContext[Job])
                dispatch(event)
            }
        val shouldStart =
            synchronized(lock) {
                if (closed || activeJob != null || !hasRequest(mutableState.value, effect)) {
                    false
                } else {
                    activeJob = job
                    true
                }
            }
        if (!shouldStart) {
            job.cancel()
            return
        }
        job.invokeOnCompletion { releaseActiveJob(job) }
        job.start()
    }

    private fun releaseActiveJob(job: Job?) {
        synchronized(lock) {
            if (activeJob === job) activeJob = null
        }
    }
}
