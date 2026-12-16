package yumo.achat.app.ui.imagevideo

import yumo.achat.core.wallet.WalletDebitSnapshot

/** Local estimate only; it never owns actual charging or fulfillment. Main-thread owner. */
internal class WalletBalanceFallback(val owner: String, val epoch: String) {
    private data class Pending(val trusted: Boolean, val facts: Long)
    private var active=true
    private var value:Long?=null
    private var blocked=false
    private var revision=0L
    private var facts=0L
    private var query=0L
    private val pending=mutableMapOf<String,Pending>()
    private val seen=mutableSetOf<String>()
    private val localRequests=mutableSetOf<String>()
    data class Query(val revision:Long,val sequence:Long)
    fun beginQuery():Query=Query(revision,++query)
    fun accept(balance:Long,ticket:Query):Boolean {
        if(!active||ticket.revision!=revision||ticket.sequence!=query||pending.isNotEmpty()||balance !in 0..Int.MAX_VALUE.toLong())return false
        value=balance;blocked=false;revision++;facts++
        return true
    }
    fun available():Int?=value?.takeIf{active&&!blocked&&pending.isEmpty()&&it in 0..Int.MAX_VALUE.toLong()}?.toInt()
    fun begin(key:String,fresh:Boolean=true) {
        if(!active||key in seen||key in pending)return
        val trusted=fresh||key in localRequests
        if(fresh)localRequests+=key
        pending[key]=Pending(trusted,facts);revision++
    }
    fun rename(from:String,to:String,trusted:Boolean) {
        val original=pending.remove(from)?:return
        if(to in seen){revision++;return}
        pending[to]=original.copy(trusted=original.trusted&&trusted);revision++
    }
    fun debit(request:String,task:String,snapshot:WalletDebitSnapshot?,confirmedAmount:Long?=snapshot?.chargedAmount) {
        val original=pending.remove(request)
        if(!active)return
        if(task in seen){seen+=request;revision++;return}
        seen+=task;seen+=request
        if(original?.trusted==true&&original.facts==facts&&snapshot!=null){value=snapshot.balanceAfter;blocked=false}
        else if(original?.trusted==true&&original.facts==facts&&!blocked&&value!=null&&confirmedAmount!=null&&confirmedAmount>=0&&value!!>=confirmedAmount){value=value!!-confirmedAmount}
        else {blocked=true}
        facts++;revision++
    }
    fun credit(key:String,amount:Long?) {
        if(!active)return
        val original=pending.remove(key)
        if(key in seen){revision++;return}
        seen+=key
        val base=value
        if(original?.trusted==true&&original.facts==facts&&!blocked&&base!=null&&amount!=null&&amount>=0){
            value=runCatching{Math.addExact(base,amount)}.getOrNull()
            blocked=value==null||value!!>Int.MAX_VALUE
        }else blocked=true
        facts++;revision++
    }
    fun failed(key:String,definite:Boolean) {
        if(pending.remove(key)!=null){if(!definite){blocked=true;facts++;localRequests.remove(key)};revision++}
    }
    fun externalChange(){if(active){blocked=true;facts++;revision++}}
    fun close(){active=false;value=null;pending.clear();revision++}
}

/** Shared by the async collector and its awaiter; historical records remain untrusted. */
internal fun WalletBalanceFallback.bindPaymentPreparation(temporary:String, baseline:String?, preparedAt:Long,
    record:yumo.achat.core.payment.PaymentRecord?):Boolean {
    if(record==null||record.userId!=owner||record.key==baseline)return false
    rename(temporary,"pay:${record.key}",yumo.achat.core.payment.PaymentProcessEvidence.fresh(record,preparedAt))
    return true
}
