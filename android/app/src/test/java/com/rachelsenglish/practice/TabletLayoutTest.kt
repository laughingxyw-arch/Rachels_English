package com.rachelsenglish.practice

import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

class TabletLayoutTest {
    @Test fun splitLayoutActivatesOnlyOnTabletLandscapeBounds() {
        assertFalse("Phone portrait stays single-pane", useTabletSplitLayout(412, 915))
        assertFalse("Phone landscape is too short for split-view", useTabletSplitLayout(915, 412))
        assertFalse("Tablet portrait stays single-pane", useTabletSplitLayout(768, 1024))
        assertFalse("Narrow split-screen window stays single-pane", useTabletSplitLayout(560, 720))
        assertTrue("Standard tablet landscape enables split-view", useTabletSplitLayout(1024, 640))
        assertTrue("Large tablet landscape enables split-view", useTabletSplitLayout(1280, 800))
    }

    @Test fun sidebarWidthStaysNearThirtyPercentWithinComfortableBounds() {
        assertEquals(300.dp, tabletSidebarWidth(900.dp))
        assertEquals(324.dp, tabletSidebarWidth(1080.dp))
        assertEquals(360.dp, tabletSidebarWidth(1400.dp))
    }

    @Test fun readingColumnPaddingCentersWidePanesWithoutCrampingNarrowOnes() {
        assertEquals(16.dp, readingColumnPadding(412))
        assertEquals(16.dp, readingColumnPadding(680))
        assertEquals(60.dp, readingColumnPadding(800))
    }
}
