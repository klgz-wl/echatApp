package yumo.achat.app.ui.imagevideo

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import yumo.achat.core.backend.DramaPage

internal fun <T> visibleRanking(items: List<T>, expanded: Boolean): List<T> = items.take(if(expanded) 10 else 4)

/** One session/filter owns this controller. Reload and disposal invalidate even uncancellable responses. */
internal class DramaPageController<T>(private val scope: CoroutineScope, private val identity: (T) -> String,
    private val onResult: (Map<String,Any>)->Unit = {},
    private val fetch: suspend (Int) -> DramaPage<T>) {
    var hasSuccessfulResponse by mutableStateOf(false); private set
    val readyForView:Boolean get()=hasSuccessfulResponse && !loading && !failed
    var items by mutableStateOf(emptyList<T>()); private set
    val tailIdentity: String get() = items.lastOrNull()?.let(identity).orEmpty()
    var loading by mutableStateOf(false); private set
    var refreshing by mutableStateOf(false); private set
    var refreshRevision by mutableStateOf(0L); private set
    var failed by mutableStateOf(false); private set
    var hasMore by mutableStateOf(false); private set
    private var operation="initial"
    private var attempted=false
    private fun emit(values:Map<String,Any>){try{onResult(values)}catch(_:Exception){}}
    private var nextPage=1
    private var revision=0L
    private var closed=false
    private var work: Job?=null
    private var failedPage:Int?=null
    fun reload() {
        if(closed)return
        val nextOperation=if(attempted)"refresh" else "initial"
        attempted=true; revision++; work?.cancel(); loading=false
        request(1,nextOperation,false)
    }
    fun more() {
        if(closed || loading)return
        val retryPage=failedPage
        if(retryPage!=null)request(retryPage,operation,true)
        else if(hasMore)request(nextPage,if(nextPage>1)"load_more" else operation,false)
    }
    private fun request(requested:Int,requestOperation:String,retry:Boolean) {
        if(closed || loading)return
        val version=revision
        operation=requestOperation;loading=true;refreshing=requested==1 && items.isNotEmpty() || requestOperation=="refresh";failed=false
        work=scope.launch {
            try {
                val response=fetch(requested)
                if(closed || version!=revision)return@launch
                require(response.page==requested && response.pageSize>0 && response.total>=0)
                hasSuccessfulResponse=true
                items=((if(requested==1)emptyList() else items)+response.items).distinctBy(identity)
                hasMore=response.hasMore && response.items.isNotEmpty(); nextPage=requested+1;failedPage=null
                if(requested==1)refreshRevision++
                emit(mapOf("stage" to "list","operation" to requestOperation,"is_retry" to retry,"is_success" to true,"page_no" to requested,"item_count" to response.items.size,"total_loaded" to items.size,"has_more" to hasMore))
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { if(!closed && version==revision) {failed=true;failedPage=requested;emit(mapOf("stage" to "list","operation" to requestOperation,"is_retry" to retry,"is_success" to false,"page_no" to requested,"fail_reason" to dramaDiscoveryFailureReason(e))) } }
            finally { if(!closed && version==revision){loading=false;refreshing=false} }
        }
    }
    fun close() { closed=true; revision++; work?.cancel() }
}

internal fun dramaDiscoveryFailureReason(error:Exception):String = when(error) {
 is java.io.IOException -> "network"
 is yumo.achat.core.backend.AchatBackendHttpException -> when(error.statusCode) {
  401 -> "unauthorized";403 -> "forbidden";in 500..599 -> "server";else -> "unavailable"
 }
 else -> "unavailable"
}
