package yumo.achat.app.ui.live

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LiveQuoteSheetTest {
 @get:Rule val compose=createComposeRule()
 @Test fun quoteShowsRealAmountsAndRecordingNoteWithoutInventingRating() {
  var starts=0;var closes=0
  compose.setContent { MaterialTheme { LiveQuoteSheet(LiveQuoteUi("Real Host",null,37,3,111),false,false,null,{starts++},{closes++},{}) } }
  compose.onNodeWithText("Real Host").assertIsDisplayed()
  compose.onNodeWithText("Minimum 3 minutes · ◆ 111 upfront").assertIsDisplayed()
  compose.onNodeWithText("You get recording of your show").assertIsDisplayed()
  compose.onNodeWithText("382 Ratings").assertDoesNotExist()
  val instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
  java.io.File(instrumentation.targetContext.cacheDir,"live-quote-preview.png").outputStream().use {
   instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
  }
  compose.onNodeWithText("Start ◆ 37 / min").performClick()
  compose.onNodeWithContentDescription("Close").performClick()
  compose.runOnIdle {assertEquals(1,starts);assertEquals(1,closes)}
 }
 @Test fun erroredQuoteCannotConfirmAndCanRetry() {
  var retries=0
  compose.setContent { MaterialTheme { LiveQuoteSheet(LiveQuoteUi("Host",null,37,3,111),false,false,"Quote unavailable",{},{},{retries++}) } }
  compose.onNodeWithText("Start ◆ 37 / min").assertIsNotEnabled()
  compose.onNodeWithText("Retry").performClick()
  compose.runOnIdle {assertEquals(1,retries)}
 }
 @Test fun busyQuoteBlocksStartingButAllowsClosing() {
  var closes=0
  compose.setContent { MaterialTheme { LiveQuoteSheet(LiveQuoteUi("Host",null,37,3,111),false,true,null,{},{closes++},{}) } }
  compose.onNodeWithText("Start ◆ 37 / min").assertIsNotEnabled()
  compose.onNodeWithContentDescription("Close").performClick()
  compose.runOnIdle {assertEquals(1,closes)}
 }
}
