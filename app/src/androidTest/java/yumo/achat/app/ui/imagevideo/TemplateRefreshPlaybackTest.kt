package yumo.achat.app.ui.imagevideo

import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.media3.ui.PlayerView
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import yumo.achat.core.backend.TemplateLoadResult
import yumo.achat.core.backend.VisualTemplate

class TemplateRefreshPlaybackTest {
 @get:Rule val compose=createComposeRule()
 @Test fun entryRefreshAndFailureKeepTheSamePlayingVideo() {
  val template=VisualTemplate("retained",null,null,"Video","android.resource://yumo.achat.app/raw/drama_test_video","","video/mp4",720,1280,5,0,1,2)
  var state by mutableStateOf(AchatBackendUiState(videoTemplates=listOf(template),videoTemplatesLoading=false))
  lateinit var root:View
  var retried=false
  compose.setContent {
   root=LocalView.current.rootView
   TemplateFeedPager(state.videoTemplates,1,state.videoTemplatesLoading,state.videoTemplateErrorMessage,
    {retried=true},true,{},{},null,{},emptyList(),{})
  }
  compose.waitUntil(15_000) {compose.onAllNodesWithTag("template-video-frame").fetchSemanticsNodes().size==1}
  lateinit var initialPlayer:PlayerView
  lateinit var initialEngine:androidx.media3.common.Player
  compose.runOnIdle {initialPlayer=players(root).single();initialEngine=requireNotNull(initialPlayer.player);state=state.withTemplateLoadStarted(TemplateSection.Video)}
  compose.runOnIdle {assertSame(initialPlayer,players(root).single());assertSame(initialEngine,initialPlayer.player)}
  compose.onNodeWithTag("template-video-frame").assertIsDisplayed()
  compose.runOnIdle {state=state.withTemplateLoadResult("video",TemplateLoadResult(emptyList(),"HTTP 503"))}
  compose.runOnIdle {assertSame(initialPlayer,players(root).single());assertSame(initialEngine,initialPlayer.player)}
  compose.onNodeWithTag("template-video-frame").assertIsDisplayed()
  compose.onNodeWithText("RETRY").performClick()
  compose.runOnIdle {assertTrue(retried)}
 }
 private fun players(view:View):List<PlayerView> = (if(view is PlayerView)listOf(view) else emptyList()) +
  (if(view is ViewGroup)(0 until view.childCount).flatMap {players(view.getChildAt(it))} else emptyList())
}
