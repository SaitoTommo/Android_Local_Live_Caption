package com.localcaption.app

import com.localcaption.app.data.db.SegmentEntity
import com.localcaption.app.data.model.AudioSourceType
import com.localcaption.app.ui.common.formatClock
import com.localcaption.app.ui.history.playbackSegmentIndex
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackIndexTest {
    private fun cue(start: Long) = SegmentEntity(
        sessionId = 1, startMs = start, endMs = start + 500,
        text = "test", audioSource = AudioSourceType.LOCAL_FILE,
    )

    @Test fun followsCuesAcrossSilenceAndSeeks() {
        val cues = listOf(cue(500), cue(1500), cue(2000))
        assertEquals(-1, playbackSegmentIndex(emptyList(), 500))
        assertEquals(-1, playbackSegmentIndex(cues, 499))
        assertEquals(0, playbackSegmentIndex(cues, 500))
        assertEquals(0, playbackSegmentIndex(cues, 1400))
        assertEquals(2, playbackSegmentIndex(cues, 2000))
        assertEquals(2, playbackSegmentIndex(cues, 3000))
        assertEquals(1, playbackSegmentIndex(cues, 1700))
    }

    @Test fun searchesLongRecordingsWithoutScanningTheTranscript() {
        var reads = 0
        val cues = object : AbstractList<SegmentEntity>() {
            override val size = 100_000
            override fun get(index: Int): SegmentEntity {
                reads++
                return cue(index * 1000L)
            }
        }
        assertEquals(99123, playbackSegmentIndex(cues, 99_123_456))
        check(reads <= 17)
    }

    @Test fun clockFormattingKeepsLeadingZeroes() {
        assertEquals("00:00", formatClock(-1))
        assertEquals("01:09", formatClock(69999))
        assertEquals("59:59", formatClock(3599999))
        assertEquals("1:00:00", formatClock(3600000))
    }
}
