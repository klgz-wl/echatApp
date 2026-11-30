package yumo.achat.app.ui.live

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.material3.Text
import androidx.compose.ui.test.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Exercises native decoded frames and MediaPlayer callbacks, never uses screenshots as evidence. */
class NativeLivePlaybackTest {
 @get:Rule val compose=createComposeRule()

 @Test fun actualFramesHandoffSeekDeadlineAndPause() {
  val context=InstrumentationRegistry.getInstrumentation().targetContext
  val file=File(context.cacheDir,"native-live-${System.nanoTime()}.mp4")
  encodeVideo(file)
  lateinit var layers:LiveVideoLayers
  val starts=java.util.concurrent.CopyOnWriteArrayList<Long>()
  val positions=java.util.concurrent.CopyOnWriteArrayList<Pair<Long,Long>>()
  val errors=java.util.concurrent.CopyOnWriteArrayList<Long>()
  compose.setContent { AndroidView(factory={LiveVideoLayers(it).also{view->layers=view;view.started={v->starts.add(v)};view.position={v,p->positions.add(v to p)};view.failed={v->errors.add(v)};view.foreground(true);view.show(LiveMediaTarget(file.toURI().toString(),1),true,false)}},modifier=Modifier.fillMaxSize()) }
  try {
   compose.waitUntil(10_000){starts.contains(1L)}
   compose.runOnIdle { assertEquals(1,layers.childCount);layers.show(LiveMediaTarget(file.toURI().toString(),2,startPositionMillis=500),true,true);assertEquals(2,layers.childCount) }
   compose.waitUntil(10_000){starts.contains(2L)}
   compose.waitUntil(5_000){positions.any{it.first==2L&&it.second>=500}}
   compose.waitUntil(5_000){var count=-1;InstrumentationRegistry.getInstrumentation().runOnMainSync{count=layers.childCount};count==1}
   compose.runOnIdle { assertTrue(errors.isEmpty());layers.show(LiveMediaTarget(file.toURI().toString(),2,deadline=SystemClock.elapsedRealtime()+250,startPositionMillis=500),true,false) }
   compose.waitUntil(5_000){var count=-1;InstrumentationRegistry.getInstrumentation().runOnMainSync{count=layers.childCount};count==0}
   assertTrue(errors.contains(2L))
   compose.runOnIdle { layers.show(LiveMediaTarget(file.toURI().toString(),3),true,false) }
   compose.waitUntil(10_000){starts.contains(3L)}
   compose.runOnIdle {
    layers.foreground(false);assertEquals(0,layers.childCount)
    layers.foreground(true);layers.show(LiveMediaTarget(file.toURI().toString(),3),true,false)
    assertEquals(0,layers.childCount)
    layers.show(null,true,false)
   }
  } finally { compose.runOnIdle{layers.dispose()};file.delete() }
 }

 @Test fun closingPlayingRoomReturnsToHome() = closePlayingRoom("HOME")
 @Test fun closingPlayingRoomReturnsToLive() = closePlayingRoom("LIVE catalog")

 private fun closePlayingRoom(source:String) {
  val context=InstrumentationRegistry.getInstrumentation().targetContext
  val file=File(context.cacheDir,"close-live-${System.nanoTime()}.mp4")
  encodeVideo(file)
  val open=mutableStateOf(true)
  val starts=java.util.concurrent.CopyOnWriteArrayList<Long>()
  compose.setContent {
   Text(source)
   if(open.value) LiveRoomScreen(LiveRoomUi("Host",ready=true),{open.value=false},{},{},{},{},{},{},{},media={
    NativeLiveMedia(LiveMediaTarget(file.toURI().toString(),1),true,{starts.add(it)},{},{},Modifier.fillMaxSize())
   })
  }
  try {
   compose.waitUntil(10_000){starts.contains(1L)}
   compose.onNodeWithContentDescription("Close").performClick()
   compose.onNodeWithContentDescription("Close").assertDoesNotExist()
   compose.onNodeWithText(source).assertIsDisplayed()
   compose.waitForIdle()
  } finally { file.delete() }
 }

 private fun encodeVideo(output:File) {
  val width=160;val height=160;val fps=20;val frames=160
  val format=MediaFormat.createVideoFormat("video/avc",width,height).apply {
   setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
   setInteger(MediaFormat.KEY_BIT_RATE,160_000)
   setInteger(MediaFormat.KEY_FRAME_RATE,fps)
   setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1)
  }
  val codec=MediaCodec.createEncoderByType("video/avc")
  val muxer=MediaMuxer(output.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
  var started=false;var track=-1
  try {
   codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);codec.start()
   var frame=0;var inputEnded=false;var outputEnded=false
   val info=MediaCodec.BufferInfo()
   val timeout=SystemClock.elapsedRealtime()+20_000
   while(!outputEnded) {
    check(SystemClock.elapsedRealtime()<timeout){"Local H264 encoder timed out"}
    if(!inputEnded){val index=codec.dequeueInputBuffer(10_000)
     if(index>=0){
      val input=codec.getInputBuffer(index)!!;input.clear()
      if(frame<frames){
       // Neutral chroma and changing luma provide real independently decoded video frames.
       val data=ByteArray(width*height*3/2){128.toByte()}
       java.util.Arrays.fill(data,0,width*height,(32+(frame%80)*2).toByte())
       input.put(data);codec.queueInputBuffer(index,0,data.size,frame*1_000_000L/fps,0);frame++
      }else{codec.queueInputBuffer(index,0,0,frame*1_000_000L/fps,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnded=true}
     }
    }
    when(val index=codec.dequeueOutputBuffer(info,10_000)) {
     MediaCodec.INFO_OUTPUT_FORMAT_CHANGED->{check(!started);track=muxer.addTrack(codec.outputFormat);muxer.start();started=true}
     else->if(index>=0){
      val buffer=codec.getOutputBuffer(index)!!
      if(info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG!=0)info.size=0
      if(info.size>0){check(started);buffer.position(info.offset);buffer.limit(info.offset+info.size);muxer.writeSampleData(track,buffer,info)}
      outputEnded=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0
      codec.releaseOutputBuffer(index,false)
     }
    }
   }
  } finally { runCatching{codec.stop()};codec.release();if(started)runCatching{muxer.stop()};muxer.release() }
  check(output.length()>0){"Local video is empty"}
 }
}
