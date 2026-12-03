package yumo.achat.app.ui.imagevideo

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import java.util.concurrent.atomic.AtomicReference
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import yumo.achat.app.ui.theme.AchatTheme

class MyTasksGesturesTest {
 @get:Rule val compose=createComposeRule()
 private fun tasks(size:Int=20)=(0 until size).map { TrackedGenerationTask("task-$it","Task $it","image","processing",null,"",null) }
 @Test fun nearEndClaimsOnceBeforeParentLoadingChangesAndSuccessfulSameContentRefreshRearms() {
  var loadCalls=0;var refreshCalls=0;var refreshRevision by mutableIntStateOf(0)
  compose.setContent {AchatTheme{MyTasksScreen(tasks(),false,null,{},{},{refreshCalls++},hasMore=true,onLoadMore={loadCalls++},refreshRevision=refreshRevision)}}
  compose.onNodeWithTag("my-creations-list").performScrollToIndex(9)
  compose.waitUntil(5000){loadCalls==1}
  compose.waitForIdle();assertEquals(1,loadCalls)
  compose.onNodeWithText("Load more").assertDoesNotExist()
  compose.onNodeWithTag("my-creations-list").performScrollToIndex(0)
  compose.onNodeWithTag("my-creations-list").performTouchInput{swipe(Offset(centerX,height*.1f),Offset(centerX,height*.95f),600)}
  compose.waitUntil(5000){refreshCalls==1}
  compose.runOnIdle{refreshRevision++}
  compose.onNodeWithTag("my-creations-list").performScrollToIndex(9)
  compose.waitUntil(5000){loadCalls==2}
 }
 @Test fun appendErrorOnlyRetriesExplicitlyAndEmptyListRemainsPullable() {
  var calls=0;var error by mutableStateOf<String?>("Append failed. Retry")
  var values by mutableStateOf(tasks(2));var refreshCalls=0
  compose.setContent {AchatTheme{MyTasksScreen(values,false,null,{},{},{refreshCalls++},hasMore=true,paginationError=error,onLoadMore={calls++})}}
  compose.onNodeWithText("Append failed. Retry").assertIsDisplayed()
  compose.waitForIdle();assertEquals(0,calls)
  compose.onNodeWithText("Append failed. Retry").performClick();assertEquals(1,calls)
  compose.runOnIdle{values=emptyList();error=null}
  compose.onNodeWithTag("my-creations-list").performTouchInput{swipe(Offset(centerX,height*.1f),Offset(centerX,height*.95f),600)}
  compose.waitUntil(5000){refreshCalls==1}
  assertEquals(1,calls)
 }
 @Test fun hiddenOrRefreshingListNeverAutomaticallyAppendsAndResultsStillOpen() {
  var calls=0;val opened=AtomicReference<String?>(null);var active by mutableStateOf(false);var loading by mutableStateOf(false)
  // Navigation wiring needs no asynchronous image request or real remote media.
  val results=tasks(2).map{it.copy(modality="video",status="succeeded",resultUrl="file:///android_asset/gesture-result.mp4",mimeType="video/mp4")}
  compose.setContent {AchatTheme{MyTasksScreen(results,loading,null,{}, {opened.set(it.taskId)},{},hasMore=true,onLoadMore={calls++},active=active)}}
  compose.waitForIdle();assertEquals(0,calls)
  compose.onNode(hasContentDescription("Task 0") and hasClickAction()).assertIsDisplayed()
   .performSemanticsAction(SemanticsActions.OnClick){it()}
  compose.runOnIdle{assertEquals("task-0",opened.get())}
  compose.runOnIdle{loading=true;active=true}
  compose.waitForIdle();assertEquals(0,calls)
 }
}
