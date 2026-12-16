package yumo.achat.app.ui.live

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

internal class LiveFirstFrameGate {
 var rendered=false
 var updated=false
 val ready get()=rendered && updated
}
internal fun livePositionOwned(layer:Long,current:Long?,requested:Long?)=layer==current && layer==requested
internal fun liveStartAllowed(now:Long,startDeadline:Long,displayed:Boolean)=displayed || now<startDeadline
internal fun liveMayAttach(version:Long,blockedVersion:Long?,foreground:Boolean)=foreground && version!=blockedVersion

/** A duration belongs to the exact native playback version which supplied it. */
internal class LiveNativeDurationFacts {
 private var fact:Pair<Long,Long>?=null
 fun record(version:Long,millis:Long,currentVersion:Long?,active:Boolean){
  if(active&&version==currentVersion&&millis>0)fact=version to millis
 }
 fun seconds(version:Long):Double?=fact?.takeIf{it.first==version}?.second?.div(1000.0)
}

/** Owns both native textures so recomposition never rebuilds the held old video layer. */
@Composable
internal fun NativeLiveMedia(target:LiveMediaTarget?,muted:Boolean,onStarted:(Long)->Unit,onEnded:(Long)->Unit,onFailed:(Long)->Unit,modifier:Modifier=Modifier,blurSwitch:Boolean=false,onPosition:(Long,Long)->Unit={_,_->},onDuration:(Long,Long)->Unit={_,_->}) {
 val context=androidx.compose.ui.platform.LocalContext.current
 val lifecycle=LocalLifecycleOwner.current.lifecycle
 val view=remember(context){LiveVideoLayers(context)}
 val started by rememberUpdatedState(onStarted)
 val ended by rememberUpdatedState(onEnded)
 val failed by rememberUpdatedState(onFailed)
 val position by rememberUpdatedState(onPosition)
 val duration by rememberUpdatedState(onDuration)
 DisposableEffect(view,lifecycle) {
  fun sync(){view.foreground(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
  val observer=LifecycleEventObserver{_,_->sync()}
  lifecycle.addObserver(observer);sync()
  onDispose{lifecycle.removeObserver(observer);view.dispose()}
 }
 AndroidView(factory={view},modifier=modifier,update={
  it.started={version->started(version)};it.ended={version->ended(version)};it.failed={version->failed(version)}
  it.position={version,millis->position(version,millis)}
  it.duration={version,millis->duration(version,millis)}
  it.show(target,muted,blurSwitch)
 })
}

internal class LiveVideoLayers(context:Context):FrameLayout(context) {
 private val handler=Handler(Looper.getMainLooper())
 private var current:Layer?=null
 private var old:Layer?=null
 private var requested:LiveMediaTarget?=null
 private var pending:LiveMediaTarget?=null
 private var active=false
 private var blockedVersion:Long?=null
 private var mute=false
 private var blur=false
 private var fading=false
 var started:(Long)->Unit={}
 var ended:(Long)->Unit={}
 var failed:(Long)->Unit={}
 var position:(Long,Long)->Unit={_,_->}
 var duration:(Long,Long)->Unit={_,_->}

 fun foreground(value:Boolean) {
  if(active==value)return
  active=value
  if(!value){blockedVersion=requested?.version;clearLayers()}
  // A retained target cannot restart after pause; the controller supplies a fresh playback version.
 }
 fun show(target:LiveMediaTarget?,muted:Boolean,blurSwitch:Boolean) {
  mute=muted;blur=blurSwitch;requested=target
  if(target==null){blockedVersion=null;clearLayers();return}
  if(!liveMayAttach(target.version,blockedVersion,active))return
  if(target.deadline<=SystemClock.elapsedRealtime()){expireCurrent(target.version);return}
  current?.let {layer->
   if(layer.target.version==target.version){layer.target=target;layer.armDeadline();layer.volume();return}
  }
  if(!liveStartAllowed(SystemClock.elapsedRealtime(),target.startDeadline,false)){current?.silence();failed(target.version);return}
  if(fading){pending=target;current?.silence();return}
  attach(target)
 }
 private fun attach(target:LiveMediaTarget) {
  if(!active || requested?.version!=target.version)return
  val previous=current
  if(previous!=null){
   if(previous.displayed){
    old?.release()
    old=previous
    previous.freeze()
   } else previous.release()
  }
  current=null
  val layer=Layer(target)
  current=layer
  addView(layer.texture,0,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
  old?.texture?.bringToFront()
  layer.armDeadline()
  if(layer.texture.isAvailable)layer.surfaceReady(requireNotNull(layer.texture.surfaceTexture))
 }
 private fun expireCurrent(version:Long) {
  if(requested?.version!=version)return
  clearLayers()
  failed(version)
 }
 private fun finishTransition() {
  fading=false
  val next=pending;pending=null
  if(next!=null && requested?.version==next.version && active)attach(next)
 }
 private fun clearLayers() {
  pending=null;fading=false
  val a=current;val b=old
  a?.reportPosition()
  current=null;old=null
  a?.release();b?.release()
 }
 fun dispose(){blockedVersion=requested?.version;active=false;requested=null;clearLayers();handler.removeCallbacksAndMessages(null)}
 private inner class Layer(var target:LiveMediaTarget) {
  val texture=TextureView(context).apply{isOpaque=false;alpha=1f}
  private var player:MediaPlayer?=null
  private var surface:Surface?=null
  private var released=false
  private var gate=LiveFirstFrameGate()
  private var compositePosted=false
  private var prepared=false
  private var playbackStarted=false
  private val positionTask=object:Runnable {override fun run(){if(released||frozen||!playbackStarted)return;reportPosition();handler.postDelayed(this,500)}}
  fun reportPosition() {
   if(!prepared||released||!livePositionOwned(target.version,current?.target?.version,requested?.version))return
   val millis=runCatching{player?.currentPosition?.toLong()}.getOrNull()?:return
   position(target.version,millis.coerceAtLeast(0))
  }
  private fun beginPlayback(p:MediaPlayer){
   if(!valid()||player!==p||playbackStarted)return
   playbackStarted=true;volume();p.start();handler.postDelayed(positionTask,500);firstFrame()
  }
  var displayed=false
  private var frozen=false
  private var videoWidth=0
  private var videoHeight=0
  private fun fitVideo() {
   if(videoWidth<=0||videoHeight<=0||texture.width<=0||texture.height<=0)return
   val ratio=(videoWidth.toFloat()/videoHeight)/(texture.width.toFloat()/texture.height)
   texture.setTransform(android.graphics.Matrix().apply{setScale(if(ratio>1f)ratio else 1f,if(ratio<1f)1f/ratio else 1f,texture.width/2f,texture.height/2f)})
  }
  private val deadlineTask=Runnable{
   if(released)return@Runnable
   val now=SystemClock.elapsedRealtime()
   if(target.deadline>now && liveStartAllowed(now,target.startDeadline,displayed)){armDeadline();return@Runnable}
   if(target.deadline>now && !displayed){
    val version=target.version
    if(this===current)current=null
    release()
    if(requested?.version==version)failed(version)
    return@Runnable
   }
   // Native view visibility and binding are revoked synchronously, independent of Compose/animation frames.
   if(this===old){old=null;release();finishTransition()}
   else if(this===current){val version=target.version;reportPosition();current=null;release();old?.release();old=null;fading=false;pending=null;if(requested?.version==version)failed(version)}
  }
  init {
   texture.surfaceTextureListener=object:TextureView.SurfaceTextureListener {
    override fun onSurfaceTextureAvailable(s:SurfaceTexture,width:Int,height:Int)=surfaceReady(s)
    override fun onSurfaceTextureSizeChanged(s:SurfaceTexture,width:Int,height:Int) {fitVideo()}
    override fun onSurfaceTextureDestroyed(s:SurfaceTexture):Boolean {
     // TextureView is already detaching. Removing it here re-enters its surface
     // destruction before the framework has released the original texture.
     release(detachTexture=false)
     Handler(Looper.getMainLooper()).post { if(texture.parent===this@LiveVideoLayers)removeView(texture) }
     return true
    }
    override fun onSurfaceTextureUpdated(s:SurfaceTexture){if(gate.rendered){gate.updated=true;firstFrame()}}
   }
  }
  fun armDeadline(){handler.removeCallbacks(deadlineTask);val deadline=minOf(target.deadline,if(displayed)Long.MAX_VALUE else target.startDeadline);if(deadline!=Long.MAX_VALUE)handler.postDelayed(deadlineTask,(deadline-SystemClock.elapsedRealtime()).coerceAtLeast(0))}
  fun surfaceReady(s:SurfaceTexture) {
   if(released||player!=null||!active||this!==current)return
   try {
    surface=Surface(s)
    player=MediaPlayer().also {p->
     p.setSurface(surface)
     p.setOnVideoSizeChangedListener{_,w,h->videoWidth=w;videoHeight=h;fitVideo()}
     p.setOnPreparedListener{
      if(valid()){
       prepared=true
       val seek=target.startPositionMillis.coerceAtLeast(0).coerceAtMost((p.duration.toLong()-1).coerceAtLeast(0))
       if(seek>0){
        p.setOnSeekCompleteListener{completed->if(completed===p && valid())beginPlayback(p)}
        if(android.os.Build.VERSION.SDK_INT>=26)p.seekTo(seek,MediaPlayer.SEEK_CLOSEST)else @Suppress("DEPRECATION") p.seekTo(seek.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
       }else beginPlayback(p)
      }
     }
     p.setOnInfoListener{_,what,_->if(what==MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START){gate.rendered=true;firstFrame()};false}
     p.setOnCompletionListener{completed->if(valid()){
      // Read the completed native player, never a quoted/catalog clip length.
      runCatching{completed.duration.toLong()}.getOrNull()?.takeIf{it>0}?.let{duration(target.version,it)}
      ended(target.version)
     }}
     p.setOnErrorListener{_,_,_->if(valid()){silence();failed(target.version)};true}
     p.setDataSource(context,android.net.Uri.parse(target.url))
     p.prepareAsync()
    }
   }catch(_:Exception){if(valid())failed(target.version)}
  }
  private fun valid()=!released && active && this===current && requested?.version==target.version && target.deadline>SystemClock.elapsedRealtime() && liveStartAllowed(SystemClock.elapsedRealtime(),target.startDeadline,displayed)
  fun silence(){runCatching{player?.setVolume(0f,0f)}}
  fun volume(){val volume=if(mute||frozen||!valid())0f else 1f;runCatching{player?.setVolume(volume,volume)}}
  fun freeze(){reportPosition();handler.removeCallbacks(positionTask);frozen=true;silence();if(prepared)runCatching{player?.pause()};armDeadline()}
  private fun firstFrame() {
   if(!playbackStarted||!gate.ready||compositePosted||displayed||!valid())return
   compositePosted=true
   // Wait for the next choreographer frame after an actual texture update, then a composition opportunity.
   texture.postOnAnimation {texture.postOnAnimation composite@{
    if(!valid())return@composite
    displayed=true
    armDeadline()
    started(target.version)
    if(!valid())return@composite
    val outgoing=old
    if(outgoing!=null){
     fading=true
     if(blur&&android.os.Build.VERSION.SDK_INT>=31)outgoing.texture.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(14f,14f,android.graphics.Shader.TileMode.CLAMP))
     outgoing.texture.animate().alpha(0f).setDuration(240).withEndAction {
      if(old===outgoing){old=null;outgoing.release()}
      finishTransition()
     }.start()
    }
   }}
  }
  fun release(detachTexture:Boolean=true) {
   if(released)return
   reportPosition()
   released=true;handler.removeCallbacks(deadlineTask);handler.removeCallbacks(positionTask)
   texture.visibility=View.INVISIBLE
   texture.animate().cancel()
   texture.surfaceTextureListener=null
   player?.let{p->runCatching{p.setSurface(null)};runCatching{p.reset()};runCatching{p.release()}}
   player=null;surface?.release();surface=null
   if(detachTexture)removeView(texture)
  }
 }
}
