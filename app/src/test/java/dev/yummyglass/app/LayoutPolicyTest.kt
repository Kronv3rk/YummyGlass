package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class LayoutPolicyTest {
    @Test fun compactWindowsUseDock() {
        assertFalse(layoutPolicy(599).sidebar)
        assertEquals(124, layoutPolicy(360).posterWidth)
    }
    @Test fun wideWindowsUseSidebarAndLargerPosters() {
        assertTrue(layoutPolicy(600).sidebar)
        assertEquals(160, layoutPolicy(840).posterWidth)
    }
    @Test fun unknownSectionFallsBackToCatalog() {
        assertEquals(AppSection.CATALOG, AppSection.fromRoute("unknown"))
        assertEquals(AppSection.LIBRARY, AppSection.fromRoute("library"))
    }
}
