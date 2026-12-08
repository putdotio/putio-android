package io.putdotio.android.tv.auth

import io.putdotio.android.auth.AccessToken
import io.putdotio.android.tv.watchnext.TvStoredWatchNextProgram
import io.putdotio.android.tv.watchnext.TvWatchNextOwner
import io.putdotio.android.tv.watchnext.TvWatchNextProgram
import io.putdotio.android.tv.watchnext.TvWatchNextStore

internal object EmptyLegacySession : LegacyTvSession {
    override suspend fun read(): AccessToken? = null

    override suspend fun delete() = Unit
}

internal object NoOpWatchNextStore : TvWatchNextStore {
    override suspend fun programs(): List<TvStoredWatchNextProgram> = emptyList()

    override suspend fun insert(owner: TvWatchNextOwner, program: TvWatchNextProgram, engagedAtMillis: Long) = Unit

    override suspend fun update(
        rowId: Long,
        owner: TvWatchNextOwner,
        program: TvWatchNextProgram,
        engagedAtMillis: Long,
    ) = Unit

    override suspend fun delete(rowId: Long) = Unit
}
