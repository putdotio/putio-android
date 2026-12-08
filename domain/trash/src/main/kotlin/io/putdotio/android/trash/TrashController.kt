package io.putdotio.android.trash

import io.putdotio.android.catchingUnexpected
import java.io.Closeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

public class TrashController(
    private val repository: TrashRepository,
    parentScope: CoroutineScope,
) : Closeable {
    private val lock = Any()
    private val controllerJob = SupervisorJob(parentScope.coroutineContext[Job])
    private val scope = CoroutineScope(parentScope.coroutineContext + controllerJob)
    private var machine = TrashMachine()
    private val mutableState = MutableStateFlow(machine.state)
    private var job: Job? = null
    private var closed = false
    public val state: StateFlow<TrashState> = mutableState.asStateFlow()

    public fun dispatch(event: TrashEvent): Boolean = synchronized(lock) {
        if (closed || !controllerJob.isActive) return@synchronized false
        val next = machine.transition(event) ?: return@synchronized false
        update(next)
        true
    }

    private fun update(next: TrashMachine) {
        val previous = machine.request
        machine = next
        mutableState.value = next.state
        if (previous != next.request) {
            job?.cancel()
            job = null
            next.request?.let(::startRequest)
        }
    }

    private fun startRequest(request: TrashRequest) {
        val next = scope.launch(start = CoroutineStart.LAZY) {
            val completion = execute(request)
            synchronized(lock) {
                if (!closed && controllerJob.isActive && machine.request == request) {
                    job = null
                    update(completion(machine))
                }
            }
        }
        job = next
        next.start()
    }

    private suspend fun execute(request: TrashRequest): (TrashMachine) -> TrashMachine = when (request) {
        is TrashRequest.ListPage -> catchingUnexpected {
            if (request.cursor == null) repository.load() else repository.loadNextPage(request.cursor)
        }.let { result -> { it.completeList(request, result) } }
        is TrashRequest.Restore -> catchingUnexpected { repository.restore(request.item.id) }
            .let { result -> { it.completeRestore(request, result) } }
        is TrashRequest.Check -> catchingUnexpected { repository.resolveItem(request.item.id) }
            .let { result -> { it.completeCheck(request, result) } }
        is TrashRequest.Act -> catchingUnexpected {
            when (val action = request.action) {
                is TrashAction.DeleteItem -> repository.deleteItems(listOf(action.item.id))
                is TrashAction.DeleteSelected -> repository.deleteItems(action.items.map(TrashItem::id))
                TrashAction.RestoreAll, is TrashAction.RestoreSelected ->
                    repository.restoreAll(checkNotNull(request.selection))
                TrashAction.Empty -> repository.empty()
            }
        }.let { result -> { it.completeAction(request, result) } }
    }

    override fun close(): Unit = synchronized(lock) {
        closed = true
        job?.cancel()
        scope.cancel()
    }
}
