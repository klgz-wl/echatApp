package yumo.achat.app.ui.live

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import yumo.achat.app.R
import yumo.achat.app.ui.imagevideo.BottomNavigation
import yumo.achat.app.ui.imagevideo.LocalLiveMenuVisible

class LiveNavigationUiTest {
    @get:Rule val compose=createComposeRule()
    @Test fun liveFollowsEligibilityAndNeverRestoresImage() {
        val visible=mutableStateOf(false)
        var selected=-1
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val live=context.getString(R.string.live_menu)
        val image=context.getString(R.string.nav_image)
        compose.setContent { CompositionLocalProvider(LocalLiveMenuVisible provides visible.value) { BottomNavigation(0,{selected=it}) } }
        compose.onNodeWithText(live).assertDoesNotExist()
        compose.onNodeWithText(image).assertDoesNotExist()
        compose.runOnIdle { visible.value=true }
        compose.onNodeWithText(live).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(6,selected);visible.value=false }
        compose.onNodeWithText(live).assertDoesNotExist()
        compose.onNodeWithText(image).assertDoesNotExist()
    }
}
