package yumo.achat.app.ui.live

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LiveCatalogRefreshTest {
    @get:Rule val compose=createComposeRule()
    private val cards=(0 until 20).map {LivePersonaUi("host-$it","Host $it")}
    private fun pull() {
        compose.onNodeWithTag("live-catalog-scroll").performTouchInput {
            swipe(Offset(centerX,height*.10f),Offset(centerX,height*.95f),600)
        }
    }
    @Test fun nonemptyPullRefreshRunsOnceAndKeepsCardsWhileBusy() {
        var refreshes=0
        val busy=mutableStateOf(false)
        compose.setContent {MaterialTheme {
            LiveCatalogScreen(cards,busy.value,null,false,emptyList(),null,{},
                {refreshes++;busy.value=true},{},{},{},{},35,{},refreshing=busy.value)
        }}
        pull()
        compose.runOnIdle {assertEquals(1,refreshes)}
        compose.onNodeWithText("Host 0").assertExists()
        pull()
        compose.runOnIdle {assertEquals(1,refreshes)}
    }
    @Test fun emptyCatalogIsPullableWithoutClickingRefresh() {
        var refreshes=0
        val busy=mutableStateOf(false)
        compose.setContent {MaterialTheme {
            LiveCatalogScreen(emptyList(),busy.value,null,false,emptyList(),null,{},
                {refreshes++;busy.value=true},{},{},{},{},35,{},refreshing=busy.value)
        }}
        pull()
        compose.runOnIdle {assertEquals(1,refreshes)}
    }
    @Test fun reachingEndRequestsOnePageUntilLoadingAndTailAdvance() {
        var requests=0
        val content=mutableStateOf(cards)
        val loading=mutableStateOf(false)
        val revision=mutableStateOf(0)
        compose.setContent {MaterialTheme {
            // A harmless identity change forces recomposition before the VM marks its request busy.
            LiveCatalogScreen(content.value,loading.value,null,true,emptyList(),revision.value.toString(),{},
                {},{requests++},{},{},{},35,{})
        }}
        compose.onNodeWithTag("live-catalog-scroll").performScrollToIndex(19)
        compose.waitUntil(5000){requests==1}
        compose.runOnIdle {revision.value++}
        compose.waitForIdle()
        compose.runOnIdle {assertEquals(1,requests);loading.value=true}
        compose.onNodeWithTag("live-catalog-scroll").performScrollToIndex(20)
        compose.onNodeWithTag("live-pagination-loading").assertExists()
        compose.runOnIdle {
            content.value=cards+(20 until 24).map {LivePersonaUi("host-$it","Host $it")}
            loading.value=false
        }
        compose.onNodeWithTag("live-catalog-scroll").performScrollToIndex(23)
        compose.waitUntil(5000){requests==2}
        compose.runOnIdle {assertEquals(2,requests)}
    }
    @Test fun successfulRefreshRevisionAllowsPagingIdenticalTailOnceAgain() {
        var requests=0
        val refreshRevision=mutableStateOf(0L)
        compose.setContent {MaterialTheme {
            LiveCatalogScreen(cards,false,null,true,emptyList(),null,{},
                {},{requests++},{},{},{},35,{},refreshRevision=refreshRevision.value)
        }}
        compose.onNodeWithTag("live-catalog-scroll").performScrollToIndex(19)
        compose.waitUntil(5000){requests==1}
        compose.runOnIdle {refreshRevision.value++}
        compose.waitUntil(5000){requests==2}
        compose.waitForIdle()
        compose.runOnIdle {assertEquals(2,requests)}
    }
    @Test fun pagingDoesNotRunDuringLoadingErrorOrNoMore() {
        var requests=0
        val loading=mutableStateOf(true)
        val error=mutableStateOf<String?>(null)
        val more=mutableStateOf(true)
        compose.setContent {MaterialTheme {
            LiveCatalogScreen(cards,loading.value,error.value,more.value,emptyList(),null,{},
                {},{requests++},{},{},{},35,{})
        }}
        compose.onNodeWithTag("live-catalog-scroll").performScrollToIndex(19)
        compose.runOnIdle {assertEquals(0,requests);error.value="Unavailable";loading.value=false}
        compose.waitForIdle()
        compose.runOnIdle {assertEquals(0,requests);more.value=false;error.value=null}
        compose.waitForIdle()
        compose.runOnIdle {assertEquals(0,requests)}
    }
    @Test fun hiddenCatalogDoesNotRequestPages() {
        var requests=0
        compose.setContent {MaterialTheme {
            LiveCatalogScreen(cards,false,null,true,emptyList(),null,{},
                {},{requests++},{},{},{},35,{},active=false)
        }}
        compose.onNodeWithTag("live-catalog-scroll").performScrollToIndex(19)
        compose.runOnIdle {assertEquals(0,requests)}
    }
    @Test fun initialFailureKeepsExplicitRetryDistinctFromRefresh() {
        var retries=0;var refreshes=0
        compose.setContent {MaterialTheme {
            LiveCatalogScreen(emptyList(),false,"Unavailable",false,emptyList(),null,{},
                {refreshes++},{},{},{},{},35,{},onRetry={retries++})
        }}
        compose.onNodeWithText("Retry").assertIsDisplayed().performClick()
        compose.runOnIdle {assertEquals(1,retries);assertEquals(0,refreshes)}
    }
    @Test fun retainedCardsFooterRetryUsesRetryInsteadOfRefresh() {
        var retries=0;var refreshes=0;var pages=0
        compose.setContent {MaterialTheme {
            LiveCatalogScreen(cards,false,"Unavailable",true,emptyList(),null,{},
                {refreshes++},{pages++},{},{},{},35,{},onRetry={retries++})
        }}
        compose.onNodeWithTag("live-catalog-scroll").performScrollToIndex(20)
        compose.onNodeWithText("Retry").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1,retries)
            assertEquals(0,refreshes)
            assertEquals(0,pages)
        }
        compose.onNodeWithText("Refresh").assertDoesNotExist()
    }
}
