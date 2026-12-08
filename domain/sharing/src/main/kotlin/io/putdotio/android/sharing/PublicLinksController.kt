package io.putdotio.android.sharing

import io.putdotio.android.catchingUnexpected
import java.io.Closeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

public class PublicLinksController(
    private val repository: PublicLinksRepository,
    parentScope: CoroutineScope,
) : Closeable {
    private val lock = Any()
    private val controllerJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + controllerJob)
    private var machine = PublicLinksMachine()
    private val mutableState = MutableStateFlow(machine.state)
    private var closed = false
    public val state: StateFlow<PublicLinksState> = mutableState.asStateFlow()

    public fun dispatch(event: PublicLinksEvent): Boolean = synchronized(lock) {
        if (closed || !controllerJob.isActive) return@synchronized false
        val next = machine.transition(event) ?: return@synchronized false
        advance(next)
        true
    }

    private fun advance(next: PublicLinksMachine) {
        val started = next.request.takeIf { it != machine.request }
        machine = next
        mutableState.value = next.state
        started?.let(::start)
    }

    private fun start(request: PublicLinksRequest) {
        scope.launch {
            val completion: (PublicLinksMachine) -> PublicLinksMachine = when (request) {
                is PublicLinksRequest.Load -> catchingUnexpected { repository.list() }
                    .let { result -> { it.completeLoad(request, result) } }
                is PublicLinksRequest.Create -> catchingUnexpected { repository.create(request.fileId) }
                    .let { result -> { it.completeCreate(request.fileId, result) } }
                is PublicLinksRequest.Revoke -> catchingUnexpected { repository.revoke(request.link.id) }
                    .let { result -> { it.completeRevoke(request.link, result) } }
            }
            synchronized(lock) {
                if (!closed && controllerJob.isActive && machine.request == request) advance(completion(machine))
            }
        }
    }

    override fun close(): Unit = synchronized(lock) {
        closed = true
        scope.cancel()
    }
}
