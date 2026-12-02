package io.putdotio.android.playback

import androidx.annotation.MainThread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.util.UUID
import io.putdotio.android.PutioFailure
import io.putdotio.android.files.PlayedThreshold

@MainThread
public class PlaybackPositionWriter(
    private val scope: CoroutineScope,
    private val write: suspend (Long, Double) -> PlaybackRepositoryResult<Unit>,
) : Closeable {
    private val leases = linkedMapOf<String, Lease>()
    private var pending: Snapshot? = null
    private var active: Snapshot? = null
    private var activeJob: Job? = null
    private var closed = false
    private var attempts = 0L
    private val requests = Mutex()
    private val mutableFailure = MutableStateFlow<PlaybackFailure?>(null)
    internal val failure = mutableFailure.asStateFlow()

    public fun register(
        fileId: Long,
        threshold: () -> PlayedThreshold = { PlayedThreshold.DEFAULT },
        playedAtOpen: Boolean = false,
        authorized: () -> Boolean,
    ): String {
        check(!closed)
        require(fileId > 0L)
        leases.entries.removeAll { it.value.fileId == fileId }
        while (leases.size >= MAX_LEASES) leases.remove(leases.keys.first())
        val token = UUID.randomUUID().toString()
        leases[token] = Lease(fileId, authorized, threshold, rewatch = playedAtOpen)
        reconcile()
        return token
    }

    public suspend fun <T> exclusive(block: suspend () -> T): T = requests.withLock { block() }

    public suspend fun <T> supersede(fileId: Long, block: suspend () -> T): T = supersede(listOf(fileId), block)

    public suspend fun <T> supersede(fileIds: Iterable<Long>, block: suspend () -> T): T {
        val targets = fileIds.toSet()
        if (targets.isNotEmpty()) {
            leases.values.filter { it.fileId in targets }.forEach {
                it.generation++
                it.delivery = Delivery.Unsent
                it.rewatch = false
                it.playedInSession = false
            }
            if (pending?.allowed() == false) pending = null
        }
        return requests.withLock { block() }
    }

    public fun offer(token: String, report: PlaybackPositionReport) {
        val lease = leases[token]?.takeIf { !closed && report.positionMillis >= 0L && it.authorized() }
        val positionMillis = lease?.savedPosition(report) ?: return
        if (lease.delivery.covers(positionMillis)) return
        pending?.let { leases[it.token]?.settle(it.generation, it.attempt, Delivery.Unsent) }
        val snapshot = Snapshot(token, lease.fileId, positionMillis, lease.generation, ++attempts)
        lease.delivery = Delivery.Sending(positionMillis, snapshot.attempt)
        pending = snapshot
        drain()
    }

    public fun reconcile() {
        leases.values.filterNot { it.authorized() }.forEach { it.delivery = Delivery.Unsent }
        if (pending?.allowed() == false) pending = null
        if (active?.let { leases[it.token]?.authorized?.invoke() } != true) activeJob?.cancel()
        mutableFailure.value = null
    }

    override fun close() {
        closed = true
        leases.clear()
        pending = null
        activeJob?.cancel()
        mutableFailure.value = null
    }

    private fun finish(snapshot: Snapshot, failure: PlaybackFailure?) {
        if (!snapshot.allowed()) return
        val next = if (failure == null) Delivery.Saved(snapshot.positionMillis) else Delivery.Unsent
        leases[snapshot.token]?.settle(snapshot.generation, snapshot.attempt, next)
        mutableFailure.value = failure
    }

    private fun Snapshot.allowed(): Boolean =
        !closed && leases[token]?.takeIf { it.generation == generation }?.authorized?.invoke() == true

    @Suppress("TooGenericExceptionCaught")
    private fun drain() {
        if (closed || activeJob != null) return
        val snapshot = pending ?: return
        pending = null
        active = snapshot
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                requests.withLock {
                    if (snapshot.allowed()) {
                        val result = withTimeout(WRITE_TIMEOUT_MILLIS) {
                            if (snapshot.allowed()) write(snapshot.fileId, snapshot.positionMillis / MILLIS_PER_SECOND)
                            else null
                        }
                        if (result != null) finish(snapshot, (result as? PlaybackRepositoryResult.Failure)?.failure)
                    }
                }
            } catch (error: TimeoutCancellationException) {
                finish(snapshot, PlaybackFailure.Putio(PutioFailure.NetworkUnavailable(error)))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                finish(snapshot, PlaybackFailure.Putio(PutioFailure.Unexpected(error)))
            }
        }
        activeJob = job
        job.invokeOnCompletion {
            if (activeJob === job) {
                active = null
                activeJob = null
                drain()
            }
        }
        job.start()
    }

    private class Lease(
        val fileId: Long,
        val authorized: () -> Boolean,
        val threshold: () -> PlayedThreshold,
        var rewatch: Boolean,
        var delivery: Delivery = Delivery.Unsent,
        var generation: Int = 0,
    ) {
        var playedInSession = false

        fun savedPosition(report: PlaybackPositionReport): Long? {
            val offeredMillis = report.positionMillis
            val played = report.end == PlaybackSessionEnd.Ended ||
                report.end != null && threshold().reached(
                    offeredMillis / MILLIS_PER_SECOND,
                    report.durationMillis?.takeIf { it > 0L }?.let { it / MILLIS_PER_SECOND },
                )
            if (played) {
                rewatch = true
                playedInSession = true
            } else if (offeredMillis >= REWATCH_SAVE_AFTER_MILLIS) {
                rewatch = false
                playedInSession = false
            }
            return when {
                played -> PLAYED_POSITION_MILLIS
                rewatch && offeredMillis < REWATCH_SAVE_AFTER_MILLIS ->
                    PLAYED_POSITION_MILLIS.takeIf { playedInSession }
                offeredMillis >= MIN_SAVED_POSITION_MILLIS -> offeredMillis
                else -> 0L
            }
        }

        fun settle(snapshotGeneration: Int, attempt: Long, next: Delivery) {
            if (generation == snapshotGeneration && (delivery as? Delivery.Sending)?.attempt == attempt) {
                delivery = next
            }
        }
    }

    private sealed interface Delivery {
        fun covers(positionMillis: Long): Boolean = false

        data object Unsent : Delivery

        data class Sending(val positionMillis: Long, val attempt: Long) : Delivery {
            override fun covers(positionMillis: Long): Boolean = sameSecond(this.positionMillis, positionMillis)
        }

        data class Saved(val positionMillis: Long) : Delivery {
            override fun covers(positionMillis: Long): Boolean = sameSecond(this.positionMillis, positionMillis)
        }
    }

    private data class Snapshot(
        val token: String,
        val fileId: Long,
        val positionMillis: Long,
        val generation: Int,
        val attempt: Long,
    )
}

private const val MAX_LEASES = 8
private const val WRITE_TIMEOUT_MILLIS = 15_000L
private const val MILLIS_PER_SECOND = 1_000.0
private const val POSITION_DEDUP_MILLIS = 1_000L
internal const val MIN_SAVED_POSITION_MILLIS = 5_000L
private const val PLAYED_POSITION_MILLIS = 1_000L
private const val REWATCH_SAVE_AFTER_MILLIS = 60_000L

public enum class PlaybackSessionEnd {
    Stopped,
    Ended,
}

public data class PlaybackPositionReport(
    val positionMillis: Long,
    val durationMillis: Long? = null,
    val end: PlaybackSessionEnd? = null,
)

private fun sameSecond(a: Long, b: Long): Boolean = a / POSITION_DEDUP_MILLIS == b / POSITION_DEDUP_MILLIS
