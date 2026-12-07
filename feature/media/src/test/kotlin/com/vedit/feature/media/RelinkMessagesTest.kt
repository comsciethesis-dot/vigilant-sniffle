package com.vedit.feature.media

import com.vedit.core.model.FrameMath
import com.vedit.core.model.FrameRate
import com.vedit.core.model.timeline.RelinkChange
import org.junit.Assert.assertEquals
import org.junit.Test

class RelinkMessagesTest {
    private val fm = FrameMath(FrameRate.FPS_25)

    @Test fun namesEachChangedClipAndSaysUndoRestoresThem() {
        val changes = listOf(
            RelinkChange("c1", "Video 1", 0, 4_800_000, 3_000_000),
            RelinkChange("c2", "Video 1", 4_800_000, 10_000_000, null),
        )
        assertEquals(
            " The new file is shorter, so 2 clips were changed to fit: Video 1 at 0:00:00:00 now ends at 0:00:03:00 instead of " +
                "0:00:04:20; Video 1 at 0:00:04:20 removed (it started after the new file ends). Undo in the editor restores them.",
            RelinkMessages.describe(changes, fm),
        )
        assertEquals("", RelinkMessages.describe(emptyList(), fm))
    }
}
