package io.putdotio.android.files

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.putdotio.android.isNotFound
import io.putdotio.android.PutioFailure
import io.putdotio.android.PutioResult
import io.putdotio.sdk.files.PutioFileType
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

public data class ContinueWatchingEntry(
    val fileId: FilesItemId,
    val name: String,
    val positionSeconds: Double,
    val durationSeconds: Double,
    val watchedAt: Long,
    val type: PutioFileType = PutioFileType.VIDEO,
) {
    public val fraction: Float
        get() = (positionSeconds / durationSeconds).coerceIn(0.0, 1.0).toFloat()

    public val remainingSeconds: Long
        get() = (durationSeconds - positionSeconds).coerceAtLeast(0.0).toLong()

    public fun toFilesItem(): FilesItem =
        FilesItem(
            id = fileId,
            parentId = null,
            name = name,
            type = type,
            sizeBytes = 0L,
            createdAt = "",
            playback = FilesPlaybackProgress(positionSeconds, durationSeconds),
        )
}

internal fun isInProgress(
    positionSeconds: Double,
    durationSeconds: Double?,
    threshold: PlayedThreshold = PlayedThreshold.fromServer(0),
): Boolean {
    val duration = durationSeconds?.takeIf { it.isFinite() && it > 0.0 } ?: return false
    return savedPosition(positionSeconds) != null && !threshold.reached(positionSeconds, duration)
}

public interface ContinueWatchingStore {
    public fun read(): List<ContinueWatchingEntry>

    public fun write(entries: List<ContinueWatchingEntry>)
}

// One entry point per change the player, put.io or the viewer makes to the row.
@Suppress("TooManyFunctions")
public class ContinueWatching(
    private val store: ContinueWatchingStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val threshold: () -> PlayedThreshold? = { PlayedThreshold.DEFAULT },
) {
    private data class Media(val name: String, val durationSeconds: Double, val type: PutioFileType)

    private val media = mutableMapOf<FilesItemId, Media>()
    private val mutableEntries = MutableStateFlow(store.read())
    private val handledDeletes = mutableSetOf<FilesRequestId>()
    private val recheckRequests = MutableStateFlow(0)
    private var rechecksDone = 0
    private var reconciledAt: Long? = null
    private var closed = false

    public val entries: StateFlow<List<ContinueWatchingEntry>> = mutableEntries.asStateFlow()

    public fun opened(
        fileId: FilesItemId,
        name: String,
        durationSeconds: Double?,
        type: PutioFileType = PutioFileType.VIDEO,
    ) {
        val duration = durationSeconds?.takeIf { it.isFinite() && it > 0.0 } ?: return
        media[fileId] = Media(name, duration, type)
        val current = mutableEntries.value
        if (current.any { it.fileId == fileId }) {
            update(
                current.map {
                    if (it.fileId == fileId) it.copy(name = name, durationSeconds = duration, type = type) else it
                },
            )
        }
    }

    public fun renamed(fileId: FilesItemId, name: String) {
        media[fileId]?.let { media[fileId] = it.copy(name = name) }
        update(mutableEntries.value.map { if (it.fileId == fileId) it.copy(name = name) else it })
    }

    public fun positionSaved(fileId: FilesItemId, seconds: Double) {
        val current = mutableEntries.value
        val existing = current.firstOrNull { it.fileId == fileId }
        val known = media[fileId] ?: existing?.let { Media(it.name, it.durationSeconds, it.type) } ?: return
        val others = current.filterNot { it.fileId == fileId }
        if (isInProgress(seconds, known.durationSeconds, threshold() ?: PlayedThreshold.DEFAULT)) {
            val entry = ContinueWatchingEntry(fileId, known.name, seconds, known.durationSeconds, clock(), known.type)
            update(listOf(entry) + others)
        } else if (existing != null) {
            update(others)
        }
    }

    public fun clear() {
        media.clear()
        update(emptyList())
    }

    public suspend fun reconcile(
        resolve: suspend (FilesItemId) -> PutioResult<FilesItem>,
        markPlayed: suspend (FilesItemId) -> PutioResult<Unit> = { PutioResult.Success(Unit) },
    ): PutioFailure.AuthenticationRequired? {
        val last = reconciledAt
        if (closed || (last != null && clock() - last < RECONCILE_INTERVAL_MILLIS)) return null
        reconciledAt = clock()
        return readEntries(resolve, markPlayed)
    }

    public fun removed(fileId: FilesItemId): () -> Unit {
        val entry = mutableEntries.value.firstOrNull { it.fileId == fileId }
        val known = media.remove(fileId)
        update(mutableEntries.value.filterNot { it.fileId == fileId })
        return {
            if (entry != null && mutableEntries.value.none { it.fileId == fileId }) {
                media[fileId] = known ?: Media(entry.name, entry.durationSeconds, entry.type)
                update(mutableEntries.value + entry)
            }
        }
    }

    public fun removed(deletes: List<FilesDeleteOutcome>) {
        val fresh = deletes.filter { handledDeletes.add(it.requestId) }.flatMap { it.confirmedGone() }
        val entryIds = mutableEntries.value.mapTo(mutableSetOf()) { it.fileId }
        fresh.forEach { removed(it) }
        if (fresh.any { it !in entryIds }) recheckRequests.value += 1
    }

    public suspend fun recheckAfterDeletes(
        resolve: suspend (FilesItemId) -> PutioResult<FilesItem>,
    ): PutioFailure.AuthenticationRequired? {
        while (true) {
            val asked = recheckRequests.first { it > rechecksDone }
            val rejected = if (closed) null else readEntries(resolve)
            rechecksDone = asked
            if (rejected != null) return rejected
        }
    }

    private suspend fun readEntries(
        resolve: suspend (FilesItemId) -> PutioResult<FilesItem>,
        markPlayed: (suspend (FilesItemId) -> PutioResult<Unit>)? = null,
    ): PutioFailure.AuthenticationRequired? {
        for (read in mutableEntries.value) {
            val result = resolve(read.fileId)
            val failure = (result as? PutioResult.Failure)?.failure
            val rejected = (failure as? PutioFailure.AuthenticationRequired)?.takeUnless { closed }
            if (rejected != null) return rejected
            when {
                closed -> Unit
                result is PutioResult.Success ->
                    if (mutableEntries.value.any { it == read }) refresh(read, result.value, markPlayed)
                failure?.isNotFound == true -> removed(read.fileId)
            }
        }
        return null
    }

    public fun close() {
        closed = true
    }

    private suspend fun refresh(
        entry: ContinueWatchingEntry,
        item: FilesItem,
        markPlayed: (suspend (FilesItemId) -> PutioResult<Unit>)?,
    ) {
        val fileId = entry.fileId
        val duration = entry.durationSeconds
        val position = item.playback?.startFromSeconds ?: 0.0
        val reached = savedPosition(position)?.let { threshold()?.reached(it, duration) } == true
        if (reached && markPlayed != null) {
            if (markPlayed(fileId) is PutioResult.Failure || mutableEntries.value.none { it == entry }) return
        }
        val current = mutableEntries.value
        update(
            if (!reached && isInProgress(position, duration)) {
                current.map {
                    if (it.fileId != fileId) {
                        it
                    } else {
                        it.copy(name = item.name, positionSeconds = position)
                    }
                }
            } else {
                current.filterNot { it.fileId == fileId }
            },
        )
    }

    private fun update(next: List<ContinueWatchingEntry>) {
        val kept = next.sortedByDescending { it.watchedAt }.take(MAX_ENTRIES)
        if (closed || kept == mutableEntries.value) return
        mutableEntries.value = kept
        store.write(kept)
    }

    public companion object {
        public const val MAX_ENTRIES: Int = 10
        public const val RECONCILE_INTERVAL_MILLIS: Long = 15 * 60 * 1_000L
    }
}

public class DeviceContinueWatchingStore internal constructor(
    private val preferences: SharedPreferences,
    private val key: String,
) : ContinueWatchingStore {
    public constructor(context: Context, userId: Long) : this(preferences(context), "user-$userId")

    override fun read(): List<ContinueWatchingEntry> =
        preferences.getString(key, null)?.let { raw ->
            try {
                JSONArray(raw).toEntries()
            } catch (_: JSONException) {
                null
            }
        }.orEmpty()

    private val generation = wipes.get()

    override fun write(entries: List<ContinueWatchingEntry>) {
        if (wipes.get() != generation) return
        preferences.edit { putString(key, entries.toJson().toString()) }
    }

    public companion object {
        private const val PREFERENCES_NAME = "io.putdotio.android.files.continue-watching"
        private val wipes = AtomicInteger()

        private fun preferences(context: Context): SharedPreferences =
            context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

        public fun clearAll(context: Context) {
            wipes.incrementAndGet()
            preferences(context).edit { clear() }
        }
    }
}

private fun List<ContinueWatchingEntry>.toJson(): JSONArray =
    JSONArray().also { array ->
        forEach {
            array.put(
                JSONObject()
                    .put("id", it.fileId.value)
                    .put("name", it.name)
                    .put("position", it.positionSeconds)
                    .put("duration", it.durationSeconds)
                    .put("watchedAt", it.watchedAt)
                    .put("type", it.type.raw),
            )
        }
    }

private fun JSONArray.toEntries(): List<ContinueWatchingEntry> =
    (0 until length()).mapNotNull { index ->
        val entry = optJSONObject(index) ?: return@mapNotNull null
        val id = entry.optLong("id", -1L)
        val position = entry.optDouble("position", Double.NaN)
        val duration = entry.optDouble("duration", Double.NaN)
        val name = entry.optString("name")
        if (id <= 0L || name.isEmpty() || !isInProgress(position, duration)) {
            null
        } else {
            ContinueWatchingEntry(
                FilesItemId(id),
                name,
                position,
                duration,
                entry.optLong("watchedAt", 0L),
                if (entry.optString("type") == PutioFileType.AUDIO.raw) PutioFileType.AUDIO else PutioFileType.VIDEO,
            )
        }
    }

public fun FilesDeleteOutcome.confirmedGone(): List<FilesItemId> = when (status) {
    FilesDeleteStatus.NO_LONGER_AVAILABLE,
    FilesDeleteStatus.STILL_PRESENT,
    FilesDeleteStatus.SKIPPED,
    FilesDeleteStatus.TOO_LARGE_FOR_TRASH,
    -> intent.itemIds - remainingIds
    FilesDeleteStatus.CHECKING, FilesDeleteStatus.UNKNOWN -> emptyList()
}
