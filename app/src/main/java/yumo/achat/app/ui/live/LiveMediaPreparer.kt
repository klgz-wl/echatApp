package yumo.achat.app.ui.live

import yumo.achat.app.BuildConfig

import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.*
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Independent anonymous media client: no business headers, cookies, redirects or retries. */
internal class LiveMediaPreparer(private val directory:File) {
 @Volatile private var closed=false
 private val calls=java.util.Collections.synchronizedSet(mutableSetOf<Call>())
 private var pinned:Set<String> = emptySet()
 private var reservedBytes=0L
 private val activeFiles=java.util.Collections.synchronizedSet(mutableSetOf<File>())
 @Synchronized fun pin(urls:Collection<String>){pinned=urls.toSet()}
 fun exists(url:String)=runCatching{File(java.net.URI(url)).let{it.exists()&&it.length()>0}}.getOrDefault(false)
 @Synchronized private fun reserve(){
  directory.mkdirs()
  val files=directory.listFiles()?.filter{it.isFile}?.sortedBy{it.lastModified()}.orEmpty()
  var bytes=files.sumOf{it.length()}
  for(file in files){
   if(bytes+reservedBytes+BuildConfig.LIVE_MAX_CLIP_BYTES.toLong()<=BuildConfig.LIVE_CACHE_BYTES.toLong())break
   if(file.toURI().toString() in pinned||file in activeFiles)continue
   val size=file.length();if(file.delete())bytes-=size
  }
  require(bytes+reservedBytes+BuildConfig.LIVE_MAX_CLIP_BYTES.toLong()<=BuildConfig.LIVE_CACHE_BYTES.toLong()){"Live media cache is busy"}
  reservedBytes+=BuildConfig.LIVE_MAX_CLIP_BYTES
 }
 @Synchronized private fun releaseReservation(){reservedBytes-=BuildConfig.LIVE_MAX_CLIP_BYTES}
 private val client=OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).callTimeout(BuildConfig.LIVE_DOWNLOAD_TIMEOUT_MS.toLong(),TimeUnit.MILLISECONDS).build()
 suspend fun prepare(url:String):String=withContext(Dispatchers.IO) {
  check(!closed){"Live media preparation closed"}
  val uri=java.net.URI(url);require(uri.scheme=="https"&&uri.host!=null&&uri.userInfo==null)
  reserve();val target=File(directory,"${UUID.randomUUID()}.mp4");activeFiles+=target
  val call=client.newCall(Request.Builder().url(url).build());calls+=call
  try{
   if(closed){call.cancel();error("Live media preparation closed")}
   suspendCancellableCoroutine<Unit>{continuation->continuation.invokeOnCancellation{call.cancel();target.delete()};call.enqueue(object:Callback{
    override fun onFailure(call:Call,e:IOException){if(continuation.isActive)continuation.resumeWithException(IOException("Live media download failed"))}
    override fun onResponse(call:Call,response:Response){try{check(!closed);response.use{require(it.isSuccessful);val body=requireNotNull(it.body);val expected=body.contentLength();require(expected<=BuildConfig.LIVE_MAX_CLIP_BYTES.toLong());var total=0L;body.byteStream().use{input->target.outputStream().use{output->val bytes=ByteArray(32768);while(true){check(!closed);val count=input.read(bytes);if(count<0)break;total+=count;require(total<=BuildConfig.LIVE_MAX_CLIP_BYTES.toLong());output.write(bytes,0,count)}}};require(total>0&&(expected<0||expected==total))};if(continuation.isActive)continuation.resume(Unit)else target.delete()}catch(_:Exception){target.delete();if(continuation.isActive)continuation.resumeWithException(IOException("Live media incomplete"))}}
   })}
   val retriever=MediaMetadataRetriever();try{retriever.setDataSource(target.absolutePath);val frame=requireNotNull(retriever.getFrameAtTime(0));require(frame.width>0&&frame.height>0);frame.recycle()}finally{retriever.release()}
   require(!closed&&target.exists()&&target.length()>0);target.toURI().toString()
  }catch(e:Exception){target.delete();throw e}finally{calls-=call;activeFiles-=target;releaseReservation()}
 }
 fun cancelDownloads(){synchronized(calls){calls.toList()}.forEach{it.cancel()}}
 fun clear(){directory.listFiles()?.forEach{it.delete()}}
 fun close(){closed=true;cancelDownloads();clear()}
}
