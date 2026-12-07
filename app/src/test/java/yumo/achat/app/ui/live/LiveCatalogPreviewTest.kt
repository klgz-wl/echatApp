package yumo.achat.app.ui.live

import org.junit.Assert.*
import org.junit.Test

class LiveCatalogPreviewTest {
 @Test fun onlyTwoEligibleCardsCanPlay() {
  val candidates=listOf(LivePreviewCandidate("a",.49f,0),LivePreviewCandidate("b",.5f,1),LivePreviewCandidate("c",1f,2),LivePreviewCandidate("d",1f,3))
  assertEquals(setOf("c","d"),livePreviewIds(candidates,true,false))
  assertTrue(livePreviewIds(candidates,false,false).isEmpty())
  assertTrue(livePreviewIds(candidates,true,true).isEmpty())
 }
 @Test fun equalVisibilityUsesRealListOrderAndHalfVisibleQualifies() {
  assertEquals(setOf("a","b"),livePreviewIds(listOf(LivePreviewCandidate("c",.5f,2),LivePreviewCandidate("b",.5f,1),LivePreviewCandidate("a",.5f,0)),true,false))
  assertTrue(livePreviewIds(listOf(LivePreviewCandidate("a",Float.NaN,0)),true,false).isEmpty())
 }
}
