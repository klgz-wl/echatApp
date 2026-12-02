package yumo.achat.app.ui.live

/** Claim before invoking the callback: UI recomposition may precede the caller's busy state. */
internal class LivePagingGate {
    private data class Tail(val revision:Long,val count:Int,val id:String)
    private var requested:Tail?=null
    fun claim(revision:Long,count:Int,lastId:String,lastVisible:Int,loading:Boolean,error:Boolean,hasMore:Boolean,active:Boolean):Boolean {
        if(!active || loading || error || !hasMore || count<=0 || lastVisible<0 || lastVisible<(count-5).coerceAtLeast(0))return false
        val tail=Tail(revision,count,lastId)
        if(requested==tail)return false
        requested=tail
        return true
    }
}
