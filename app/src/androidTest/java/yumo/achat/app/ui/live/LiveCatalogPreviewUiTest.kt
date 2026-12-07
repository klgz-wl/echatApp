package yumo.achat.app.ui.live

import android.view.View
import android.view.ViewGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import yumo.achat.app.R

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LiveCatalogPreviewUiTest {
 @get:Rule val compose=createComposeRule()
 private fun inspect(check:(List<Player>)->Boolean):Boolean {
  var result=false
  InstrumentationRegistry.getInstrumentation().runOnMainSync {
   val players=mutableListOf<Player>()
   fun visit(view:View) {
    if(view is PlayerView)view.player?.let{players+=it}
    if(view is ViewGroup)for(i in 0 until view.childCount)visit(view.getChildAt(i))
   }
   ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).forEach{visit(it.window.decorView)}
   result=check(players)
  }
  return result
 }
 @Test fun twoMutedVideosPlayReplaceUrlsAndReleaseWhenHidden() {
  val context=InstrumentationRegistry.getInstrumentation().targetContext
  val first=File.createTempFile("preview-first-",".mp4",context.cacheDir)
  val second=File.createTempFile("preview-second-",".mp4",context.cacheDir)
  context.resources.openRawResource(R.raw.drama_test_video).use{input->first.outputStream().use{input.copyTo(it)}}
  first.copyTo(second,overwrite=true)
  val url=mutableStateOf(first.toURI().toString())
  val active=mutableStateOf(true)
  compose.setContent {MaterialTheme {
   LiveCatalogScreen(items=(0..5).map{LivePersonaUi("p$it","Host $it",previewVideoUrl=url.value)},
    loading=false,error=null,hasMore=false,categories=emptyList(),selectedCategory=null,
    onCategory={},onRefresh={},onMore={},onOpen={},onBalance={},onProfile={},balance=0,bottomBar={},active=active.value)
  }}
  try {
   compose.waitUntil(20_000){inspect{ps->ps.size==2&&ps.all{it.isPlaying&&it.currentPosition>0&&it.volume==0f&&it.repeatMode==Player.REPEAT_MODE_ONE}}}
   compose.runOnIdle{url.value=second.toURI().toString()}
   compose.waitUntil(20_000){inspect{ps->ps.size==2&&ps.all{it.isPlaying&&it.currentMediaItem?.localConfiguration?.uri.toString()==second.toURI().toString()}}}
   compose.runOnIdle{active.value=false}
   compose.waitUntil(5_000){inspect{it.isEmpty()}}
   compose.runOnIdle{active.value=true}
   compose.waitUntil(20_000){inspect{it.size==2&&it.all{p->p.isPlaying}}}
   // Broken preview addresses must release all failed players without a retry loop.
   compose.runOnIdle{url.value=File(context.cacheDir,"missing-preview.mp4").toURI().toString()}
   compose.waitUntil(15_000){inspect{it.isEmpty()}}
   compose.waitForIdle()
   assertTrue(inspect{it.isEmpty()})
  } finally {first.delete();second.delete()}
 }
}
