package io.putdotio.android.tv.files

import io.putdotio.android.files.FilesItem
import io.putdotio.android.files.FilesItemId
import io.putdotio.android.files.FilesPlaybackProgress
import io.putdotio.android.files.PlayedThreshold
import io.putdotio.sdk.files.PutioFileType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvFilesResumeTest {
    @Test
    fun aTenMinuteVideoOffersResumeUntilTheThresholdAndOnlyAPlayedMarkShowsTheEye() {
        val partWay = video(savedSeconds = 539.0)
        assertEquals(539.0, checkNotNull(partWay.resumePosition(resumePlayback = true)), 0.0)
        assertFalse(partWay.showsPlayed(PlayedThreshold.DEFAULT))

        val past = video(savedSeconds = 540.0)
        assertNull(past.resumePosition(resumePlayback = true))
        assertFalse(past.showsPlayed(PlayedThreshold.DEFAULT))
        assertEquals(540.0, checkNotNull(past.resumePosition(true, PlayedThreshold(95))), 0.0)

        val played = video(savedSeconds = 1.0)
        assertNull(played.resumePosition(resumePlayback = true))
        assertTrue(played.showsPlayed(PlayedThreshold.DEFAULT))
        assertTrue(video(savedSeconds = 30.0).showsPlayed(PlayedThreshold(0)))
    }

    private fun video(savedSeconds: Double) = FilesItem(
        id = FilesItemId(7L),
        parentId = null,
        name = "Harbor film.mp4",
        type = PutioFileType.VIDEO,
        sizeBytes = 0L,
        createdAt = "",
        playback = FilesPlaybackProgress(savedSeconds, 600.0),
    )
}
