package yumo.achat.app.ui.live

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import yumo.achat.app.MainActivity

/** Uses an already signed-in test device; does not log in, create rooms, or consume. */
class LiveMainNavigationLayoutTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Test fun actualVideoAndLiveNavigationKeepSameHeaderAndTabGeometry() {
        compose.waitUntil(60_000){compose.onAllNodes(hasText("LIVE") and isSelectable()).fetchSemanticsNodes().isNotEmpty()}
        compose.onNode(hasText("VIDEO") and isSelectable()).performClick().assertIsSelected()
        val brand=compose.onNodeWithText("Zorv").fetchSemanticsNode().boundsInRoot
        val tab=compose.onNode(hasText("VIDEO") and isSelectable()).fetchSemanticsNode().boundsInRoot
        compose.onNode(hasText("LIVE") and isSelectable()).performClick().assertIsSelected()
        val liveBrand=compose.onNodeWithText("Zorv").fetchSemanticsNode().boundsInRoot
        val liveTab=compose.onNode(hasText("VIDEO") and isSelectable()).fetchSemanticsNode().boundsInRoot
        assertEquals(brand.left,liveBrand.left,1f);assertEquals(brand.top,liveBrand.top,1f)
        assertEquals(brand.width,liveBrand.width,1f);assertEquals(brand.height,liveBrand.height,1f)
        assertEquals(tab.left,liveTab.left,1f);assertEquals(tab.top,liveTab.top,1f)
        assertEquals(tab.width,liveTab.width,1f);assertEquals(tab.height,liveTab.height,1f)
    }
}
