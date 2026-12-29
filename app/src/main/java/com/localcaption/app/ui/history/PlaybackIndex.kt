package com.localcaption.app.ui.history

import com.localcaption.app.data.db.SegmentEntity

/** SegmentDao orders cues by start time. Hold the preceding cue through silent gaps. */
internal fun playbackSegmentIndex(segments: List<SegmentEntity>, positionMs: Long): Int {
    var low = 0
    var high = segments.size
    while (low < high) {
        val middle = (low + high) ushr 1
        if (segments[middle].startMs <= positionMs) low = middle + 1 else high = middle
    }
    return low - 1
}
