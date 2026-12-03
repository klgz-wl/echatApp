package yumo.achat.app.ui.imagevideo

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import yumo.achat.core.backend.WalletTransaction

class DiamondHistoryGesturesTest {
    @get:Rule val compose=createComposeRule()
    private fun row(i:Int)=WalletTransaction("id-$i","recharge",i,"Record $i",null,"2026-12-01T00:00:00Z",null,null,null)
    private fun pull(){compose.onNodeWithTag("diamond-history-scroll").performTouchInput {
        swipe(Offset(centerX,height*.1f),Offset(centerX,height*.95f),600)
    }}
    @Test fun refreshKeepsAcceptedRecordsUntilSuccess() {
        var calls=0
        val refresh=CompletableDeferred<List<WalletTransaction>>()
        compose.setContent {MaterialTheme {DiamondHistoryScreen({calls++;if(calls==1)listOf(row(0))else refresh.await()},{})}}
        compose.onNodeWithText("Record 0").assertExists()
        pull()
        compose.waitUntil(5000){calls==2}
        compose.onNodeWithText("Record 0").assertExists()
        pull()
        compose.runOnIdle{assertEquals(2,calls);refresh.complete(listOf(row(1)))}
        compose.onNodeWithText("Record 1").assertExists()
        compose.onNodeWithText("Record 0").assertDoesNotExist()
    }
    @Test fun failedAppendRequiresExplicitRetryOfSamePage() {
        val pages=mutableListOf<Int>()
        var fail=true
        compose.setContent {MaterialTheme {DiamondHistoryScreen({page->pages+=page
            if(page==1)(0 until 20).map(::row)else if(fail)error("network")else listOf(row(20))
        },{})}}
        compose.onNodeWithTag("diamond-history-scroll").performScrollToIndex(19)
        compose.waitUntil(5000){pages.size==2}
        compose.waitForIdle()
        compose.runOnIdle{assertEquals(listOf(1,2),pages);fail=false}
        // The footer is a separate lazy item and is not composed at the last record's top.
        compose.onNodeWithTag("diamond-history-scroll").performScrollToIndex(20)
        compose.onNodeWithTag("diamond-history-retry").assertIsDisplayed().performClick()
        compose.waitUntil(5000){pages.size==3}
        compose.runOnIdle{assertEquals(listOf(1,2,2),pages)}
    }
    @Test fun failedRefreshKeepsRecordsAndRetriesFirstPage() {
        var calls=0
        var fail=true
        val pages=mutableListOf<Int>()
        compose.setContent {MaterialTheme {DiamondHistoryScreen({page->pages+=page;calls++
            if(calls>1 && fail)error("network") else listOf(row(0))
        },{})}}
        compose.onNodeWithText("Record 0").assertExists()
        pull()
        compose.waitUntil(5000){calls==2}
        compose.onNodeWithText("Record 0").assertExists()
        compose.onNodeWithTag("diamond-history-retry").performScrollTo()
        compose.runOnIdle{fail=false}
        compose.onNodeWithTag("diamond-history-retry").performClick()
        compose.waitUntil(5000){calls==3}
        compose.runOnIdle{assertEquals(listOf(1,1,1),pages)}
    }
    @Test fun emptyHistorySupportsPullRefresh() {
        var calls=0
        compose.setContent {MaterialTheme {DiamondHistoryScreen({calls++;emptyList()},{})}}
        compose.waitUntil(5000){calls==1}
        pull()
        compose.waitUntil(5000){calls==2}
    }
}
