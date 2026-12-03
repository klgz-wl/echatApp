package yumo.achat.app.ui.imagevideo
import androidx.compose.ui.test.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import yumo.achat.core.backend.*
class ShortDramaListGesturesTest {
 @get:Rule val compose=createComposeRule()
 private class Gateway:ShortDramaDiscoveryGateway {
  val historyCalls=java.util.concurrent.CopyOnWriteArrayList<Int>()
  val allCalls=java.util.concurrent.CopyOnWriteArrayList<Int>()
  var failHistory=false
  override suspend fun shortDramaHistory(page:Int,pageSize:Int):DramaPage<DramaHistoryEntry> {
   historyCalls+=page;if(failHistory)error("offline")
   return DramaPage((0 until 20).map {DramaHistoryEntry("h${page}_$it","History ${page}_$it","","episode-$it",it+1,"Episode",true,"")},40,page,pageSize)
  }
  override suspend fun shortDramas(page:Int,pageSize:Int,sort:String,tag:String):DramaPage<ShortDramaSummary> {
   allCalls+=page
   return DramaPage((0 until pageSize).map {ShortDramaSummary("d${page}_$it","Drama ${page}_$it","","e$it",emptyList(),1,true,it)},40,page,pageSize)
  }
  override suspend fun shortDramaAds()=emptyList<ShortDramaAd>()
 }
 @Test fun historyAutoPagesAndPullRefreshKeepsExistingRowsOnFailure() {
  val gateway=Gateway()
  compose.setContent {DramaHistoryScreen(gateway,{}, {_,_->})}
  compose.onNodeWithTag("drama-history-list").performScrollToIndex(19)
  compose.waitUntil(5000){gateway.historyCalls.contains(2)}
  compose.onNodeWithTag("drama-history-list").performScrollToIndex(0)
  compose.runOnIdle {gateway.failHistory=true}
  compose.onNodeWithTag("drama-history-list").performTouchInput {swipe(Offset(centerX,height*.1f),Offset(centerX,height*.95f),600)}
  compose.waitUntil(5000){gateway.historyCalls.count {it==1}==2}
  compose.onNodeWithText("History 1_0").assertExists()
  compose.onNodeWithText("Load more").assertDoesNotExist()
  compose.onNodeWithText("Refresh").assertDoesNotExist()
  compose.onNodeWithText("Load more content").assertDoesNotExist()
 }
 @Test fun allShortDramasPagesWithoutNormalButtons() {
  val gateway=Gateway()
  compose.setContent {ShortDramaDiscoveryScreen(gateway,0,false,{},{},{},{},{},{_,_->},PlayerScreenGateway())}
  compose.onNodeWithTag("drama-more-All Short Dramas").performScrollTo().performClick()
  compose.onNodeWithTag("drama-discovery-list").performScrollToIndex(7)
  compose.waitUntil(5000){gateway.allCalls.contains(2)}
  compose.onNodeWithText("Load more").assertDoesNotExist()
  compose.onNodeWithText("Refresh").assertDoesNotExist()
  compose.onNodeWithText("Load more content").assertDoesNotExist()
 }
}
