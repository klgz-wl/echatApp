package yumo.achat.app.ui.live

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LiveScreensTest {
 @get:Rule val compose = createComposeRule()
 @Test fun failedRoomStopsLoadingAndRetryRestoresLoading() {
  val state=mutableStateOf(LiveRoomUi("Host",error="Live streaming is currently unavailable."))
  compose.setContent { MaterialTheme { LiveRoomScreen(state.value,{},{},{},{},{},{},{},{},{}) } }
  compose.onNodeWithText("Live streaming is currently unavailable.").assertIsDisplayed()
  compose.onNodeWithText("Retry").assertIsDisplayed()
  compose.onAllNodes(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate)).assertCountEquals(0)
  compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
  compose.onNodeWithText("Tip").assertIsNotEnabled()
  compose.onNodeWithText("Starting something private").assertIsNotEnabled()
  compose.runOnIdle {state.value=state.value.copy(error=null)}
  compose.onAllNodes(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate)).assertCountEquals(1)
 }
 @Test fun roomSwitchesPublicControlsToPrivateActions() {
  val state=mutableStateOf(LiveRoomUi("Real host",ready=true))
  compose.setContent { MaterialTheme { LiveRoomScreen(state.value,{},{},{},{},{},{},{},{},{}) } }
  compose.onNodeWithText("Tip").assertIsDisplayed()
  compose.onNodeWithText("Starting something private").assertIsDisplayed()
  compose.runOnIdle { state.value=state.value.copy(privateRoom=true,elapsedSeconds=3600) }
  compose.onNodeWithText("Request Actions").assertIsDisplayed()
  compose.onNodeWithText("Tip").assertDoesNotExist()
  compose.onNodeWithText("Private Show · 60:00").assertIsDisplayed()
  compose.onNodeWithText("LIVE").assertIsDisplayed()
 }
 @Test fun privateRoomLiveBadgeFollowsMediaReadinessWithoutHidingPrivateTimer() {
  val state=mutableStateOf(LiveRoomUi("Real host",privateRoom=true,ready=false,elapsedSeconds=75))
  compose.setContent { MaterialTheme { LiveRoomScreen(state.value,{},{},{},{},{},{},{},{},{}) } }
  compose.onNodeWithText("LIVE").assertDoesNotExist()
  compose.onNodeWithText("Private Show · 01:15").assertIsDisplayed()
  compose.runOnIdle { state.value=state.value.copy(ready=true) }
  compose.onNodeWithText("LIVE").assertIsDisplayed()
  compose.onNodeWithText("Private Show · 01:15").assertIsDisplayed()
  compose.onNodeWithText("Request Actions").assertIsDisplayed()
  compose.onNodeWithText("Tip").assertDoesNotExist()
  compose.runOnIdle { state.value=state.value.copy(ready=false) }
  compose.onNodeWithText("LIVE").assertDoesNotExist()
  compose.onNodeWithText("Private Show · 01:15").assertIsDisplayed()
 }
 @Test fun emptyCategoriesNeverInventHotOrTrendingTabs() {
  compose.setContent { MaterialTheme { LiveCatalogScreen(emptyList(),false,null,false,emptyList(),null,{},{},{},{},{},{},0,{}) } }
  compose.onNodeWithText("No live streams available").assertIsDisplayed()
  compose.onNodeWithText("Hot").assertDoesNotExist()
  compose.onNodeWithText("Trending").assertDoesNotExist()
 }
 @Test fun continueWatchingOnlyInvokesContinueCallback() {
  var ends=0;var continues=0
  compose.setContent { MaterialTheme { LiveEndConfirmation("Host",null,3,false,null,{ends++},{continues++}) } }
  compose.onNodeWithText("Continue watching").performClick()
  compose.runOnIdle {assertEquals(0,ends);assertEquals(1,continues)}
 }
 @Test fun disabledPrivateRoomDialogShowsExactTextAndCanClose() {
  val visible=mutableStateOf(true)
  compose.setContent { MaterialTheme {
   androidx.compose.material3.Text("Public room")
   if(visible.value)LivePrivateUnavailableDialog{visible.value=false}
  } }
  compose.onNodeWithText("This streamer has not enabled private live rooms.").assertIsDisplayed()
  compose.onNodeWithContentDescription("Close").performClick()
  compose.onNodeWithText("This streamer has not enabled private live rooms.").assertDoesNotExist()
  compose.onNodeWithText("Public room").assertIsDisplayed()
 }
 @Test fun roomKeepsLongHostClearOfControlsAndSendsThroughExistingCallback() {
  var sent="";var tips=0;var privateStarts=0
  compose.setContent { MaterialTheme {
   LiveRoomScreen(LiveRoomUi("A streamer with a very long display name",audience=109,ready=true,
    messages=listOf(LiveMessageUi("1","Viewer","A long chat message that wraps naturally onto a second line without hiding controls."))),
    {},{},{},{tips++},{privateStarts++},{},{sent=it},{},{})
  } }
  val host=compose.onNodeWithTag("live-room-host").fetchSemanticsNode().boundsInRoot
  val report=compose.onNodeWithContentDescription("Report content").fetchSemanticsNode().boundsInRoot
  org.junit.Assert.assertTrue(host.right <= report.left)
  compose.onNodeWithText("LIVE").assertIsDisplayed()
  compose.onNodeWithText("109 audience").assertIsDisplayed()
  compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
  compose.onNodeWithContentDescription("message…").performTextInput("Hello")
  compose.onNodeWithContentDescription("Send message").performClick()
  compose.onNodeWithText("Tip").performClick()
  compose.onNodeWithText("Starting something private").performClick()
  compose.runOnIdle {assertEquals("Hello",sent);assertEquals(1,tips);assertEquals(1,privateStarts)}
 }
 @Test fun busyRoomDisablesSendingAndPaidActionsWhileCloseRemainsAvailable() {
  var closed=0
  compose.setContent { MaterialTheme {
   LiveRoomScreen(LiveRoomUi("Host",ready=true,busy=true),{closed++},{},{},{},{},{},{},{},{})
  } }
  compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
  compose.onNodeWithText("Tip").assertIsNotEnabled()
  compose.onNodeWithText("Starting something private").assertIsNotEnabled()
  compose.onNodeWithContentDescription("Close").performClick()
  compose.runOnIdle {assertEquals(1,closed)}
 }
 @Test fun commentsShowSenderAndDraftClearsOnlyForMatchingAcceptedMessage() {
  val state=mutableStateOf(LiveRoomUi("Host",ready=true,messages=listOf(LiveMessageUi("1","Alice","Hello"))))
  var sent=""
  val restoration=androidx.compose.ui.test.junit4.StateRestorationTester(compose)
  restoration.setContent { MaterialTheme { LiveRoomScreen(state.value,{},{},{},{},{},{},{sent=it},{},{}) } }
  compose.onNodeWithText("Alice: Hello").assertIsDisplayed()
  val input=compose.onNodeWithContentDescription("message…")
  input.performTextInput("My comment")
  compose.onNodeWithContentDescription("Send message").performClick()
  compose.runOnIdle {assertEquals("My comment",sent);state.value=state.value.copy(error="Send failed")}
  input.assertTextEquals("My comment")
  compose.runOnIdle {state.value=state.value.copy(commentSentSerial=1,lastSentComment="Older comment")}
  input.assertTextEquals("My comment")
  compose.runOnIdle {state.value=state.value.copy(commentSentSerial=2,lastSentComment="My comment",error=null)}
  input.assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.EditableText, androidx.compose.ui.text.AnnotatedString("")))
  compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
  input.performTextInput("My comment")
  restoration.emulateSavedInstanceStateRestore()
  input.assertTextEquals("My comment")
 }
}
