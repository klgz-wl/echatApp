package yumo.achat.app.ui.live

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

internal data class LivePreviewCandidate(val id:String,val visibleFraction:Float,val index:Int)
internal fun livePreviewIds(candidates:List<LivePreviewCandidate>,active:Boolean,scrolling:Boolean):Set<String> {
 if(!active||scrolling)return emptySet()
 return candidates.filter{it.visibleFraction.isFinite()&&it.visibleFraction>=.5f}
  .sortedWith(compareByDescending<LivePreviewCandidate>{it.visibleFraction}.thenBy{it.index})
  .distinctBy{it.id}.take(2).map{it.id}.toSet()
}

/** Anonymous promotional media only: no room controller, billing callbacks or business headers. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun LiveCatalogPreview(url:String,onFailed:()->Unit,modifier:Modifier=Modifier) {
 val context=LocalContext.current
 val failed by rememberUpdatedState(onFailed)
 var firstFrame by remember(url){mutableStateOf(false)}
 val player=remember(context,url){ExoPlayer.Builder(context).setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
  .setBufferDurationsMs(500,3000,250,500).setTargetBufferBytes(3*1024*1024).build()).build().apply {
  volume=0f;repeatMode=Player.REPEAT_MODE_ONE
 }}
 DisposableEffect(player,url) {
  var owned=true
  val listener=object:Player.Listener {
   override fun onRenderedFirstFrame(){if(owned)firstFrame=true}
   override fun onPlayerError(error:PlaybackException){if(owned)failed()}
  }
  player.addListener(listener)
  player.setMediaItem(MediaItem.fromUri(url));player.prepare();player.playWhenReady=true
  onDispose {owned=false;player.removeListener(listener);player.release()}
 }
 AndroidView(factory={PlayerView(it).apply {
  useController=false;resizeMode=AspectRatioFrameLayout.RESIZE_MODE_ZOOM
  this.player=player;isClickable=false;isFocusable=false
 }},modifier=modifier.alpha(if(firstFrame)1f else 0f),update={it.player=player},onRelease={it.player=null})
}
