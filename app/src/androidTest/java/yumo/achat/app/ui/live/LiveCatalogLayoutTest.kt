package yumo.achat.app.ui.live

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import yumo.achat.app.ui.imagevideo.BottomNavigation
import yumo.achat.app.ui.imagevideo.LocalLiveMenuVisible
import yumo.achat.app.ui.imagevideo.LocalShortMenuVisible
import yumo.achat.app.ui.imagevideo.ZorvBrandHeader

class LiveCatalogLayoutTest {
    @get:Rule val compose=createComposeRule()
    @Test fun switchingFromVideoToLivePreservesHeaderAndBottomTabBounds() {
        val live=mutableStateOf(false)
        compose.setContent { MaterialTheme {
            CompositionLocalProvider(LocalLiveMenuVisible provides true,LocalShortMenuVisible provides true) {
                if(live.value)LiveCatalogScreen(emptyList(),false,null,false,emptyList(),null,{},{},{},{},{},{},35,{BottomNavigation(6,{})})
                else Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal=16.dp,vertical=8.dp)) {
                    ZorvBrandHeader(35,null,{},{},{},horizontalPadding=4.dp)
                    Box(Modifier.weight(1f))
                    BottomNavigation(5,{})
                }
            }
        } }
        val brand=compose.onNodeWithText("Zorv").fetchSemanticsNode().boundsInRoot
        val tab=compose.onNodeWithText("VIDEO").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { live.value=true }
        assertBounds(brand,compose.onNodeWithText("Zorv").fetchSemanticsNode().boundsInRoot)
        assertBounds(tab,compose.onNodeWithText("VIDEO").fetchSemanticsNode().boundsInRoot)
    }
    @Test fun refreshFooterIsBelowLastCardInsteadOfOccupyingSecondColumn() {
        compose.setContent { MaterialTheme {
            LiveCatalogScreen(listOf(LivePersonaUi("host","Host")),false,null,false,emptyList(),null,{},{},{},{},{},{},35,{})
        } }
        val card=compose.onNodeWithText("Host").fetchSemanticsNode().boundsInRoot
        val refresh=compose.onNodeWithText("Refresh").fetchSemanticsNode().boundsInRoot
        assertTrue("Paging footer must be below the last card",refresh.top>=card.bottom)
    }
    private fun assertBounds(expected:Rect,actual:Rect) {
        assertEquals("left",expected.left,actual.left,1f)
        assertEquals("top",expected.top,actual.top,1f)
        assertEquals("width",expected.width,actual.width,1f)
        assertEquals("height",expected.height,actual.height,1f)
    }
}
