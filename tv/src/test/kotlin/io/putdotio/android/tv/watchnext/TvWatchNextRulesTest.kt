package io.putdotio.android.tv.watchnext

import io.putdotio.android.files.PlayedThreshold
import org.junit.Assert.assertEquals
import org.junit.Test

class TvWatchNextRulesTest {
    private val video = TvWatchNextMedia(
        fileId = 7L,
        title = "Harbor film.mp4",
        durationSeconds = 600.0,
        posterUrl = "https://api.put.io/screenshots/abc.jpg",
        isVideo = true,
    )

    @Test
    fun `a video saved part way is a Continue card at that position`() {
        assertEquals(
            TvWatchNextChange.Publish(
                TvWatchNextProgram(
                    fileId = 7L,
                    title = "Harbor film.mp4",
                    posterUrl = "https://api.put.io/screenshots/abc.jpg",
                    positionMillis = 125_500L,
                    durationMillis = 600_000L,
                ),
            ),
            watchNextChange(video, 125.5),
        )
        assertEquals(TvWatchNextChange.Publish::class, watchNextChange(video, 5.0)::class)
        assertEquals(TvWatchNextChange.Publish::class, watchNextChange(video, 539.9)::class)
    }

    @Test
    fun `a video past the played threshold leaves the row`() {
        assertEquals(TvWatchNextChange.Remove(7L), watchNextChange(video, 540.0))
        assertEquals(TvWatchNextChange.Remove(7L), watchNextChange(video, 600.0))
        assertEquals(TvWatchNextChange.Publish::class, watchNextChange(video, 560.0, PlayedThreshold(95))::class)
        assertEquals(TvWatchNextChange.Publish::class, watchNextChange(video, 599.0, PlayedThreshold(0))::class)
    }

    @Test
    fun `an unstarted or played video leaves the row`() {
        assertEquals(TvWatchNextChange.Remove(7L), watchNextChange(video, 0.0))
        assertEquals(TvWatchNextChange.Remove(7L), watchNextChange(video, 1.0))
        assertEquals(TvWatchNextChange.Remove(7L), watchNextChange(video, 4.9))
        assertEquals(TvWatchNextChange.Remove(7L), watchNextChange(video.copy(durationSeconds = null), 0.0))
    }

    @Test
    fun `audio, and a video without a duration to show progress against, change nothing`() {
        assertEquals(TvWatchNextChange.None, watchNextChange(video.copy(isVideo = false), 125.0))
        assertEquals(TvWatchNextChange.None, watchNextChange(video.copy(durationSeconds = null), 125.0))
    }
}
