package yumo.achat.app.ui.imagevideo

import androidx.compose.ui.test.*
import androidx.compose.runtime.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import yumo.achat.core.backend.VisualTemplate

class TemplateFeedSharedCardTest {
 @get:Rule val compose=createComposeRule()
 @Test fun videoCatalogUsesHomeFrameAndSingleInCardAction() {
  val template=VisualTemplate("catalog",null,null,"Catalog","https://example.test/image.webp","","image/webp",720,1280,5,0,1,2)
  var used:String?=null
  compose.setContent {
   TemplateFeedPager(listOf(template),1,false,null,{},false,{},{},null,{},emptyList(),{used=it.id})
  }
  compose.onNodeWithTag("home-feed-card-frame").assertIsDisplayed()
  compose.onAllNodesWithText("Use Template").assertCountEquals(1)
  compose.onNodeWithText("Use Template").performClick()
  compose.runOnIdle {assertEquals("catalog",used)}
  compose.onNodeWithContentDescription("Play template").assertDoesNotExist()
 }
 @Test fun loadingErrorEmptyAndReadyKeepTheSameCardFrame() {
  var stage by mutableStateOf(0)
  val template=VisualTemplate("catalog",null,null,"Catalog","https://example.test/image.webp","","image/webp",720,1280,5,0,1,2)
  compose.setContent {
   TemplateFeedPager(if(stage==3)listOf(template) else emptyList(),1,stage==0,
    if(stage==1)"HTTP 503" else null,{},false,{},{},null,{},emptyList(),{})
  }
  val expected=compose.onNodeWithTag("home-feed-card-frame").fetchSemanticsNode().boundsInRoot
  for(next in 1..3) {
   compose.runOnIdle {stage=next}
   assertEquals(expected,compose.onNodeWithTag("home-feed-card-frame").fetchSemanticsNode().boundsInRoot)
  }
 }

}
