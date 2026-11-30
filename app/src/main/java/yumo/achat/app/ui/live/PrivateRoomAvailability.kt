package yumo.achat.app.ui.live

import org.json.JSONObject
import yumo.achat.core.live.LiveServiceException

private val confirmationFields = setOf("quote_id", "visit_id", "client_instance_id", "confirmed", "idempotency_key")
private fun sameConfirmation(a:JSONObject,b:JSONObject):Boolean =
    a.length()==confirmationFields.size && b.length()==confirmationFields.size &&
        confirmationFields.all { a.has(it) && b.has(it) && a.get(it)==b.get(it) }

internal fun privateUnavailableReceiptKey(prefix:String,body:JSONObject) =
    "$prefix:private-rejection:${body.getString("idempotency_key")}"

internal fun firstPrivateUnavailable(error:LiveServiceException,firstAttempt:Boolean):Boolean =
    firstAttempt && error.httpStatus==409 && error.code=="LIVE_UNCONFIGURED"

/** The rejection is tied to the exact original operation, never a new room or quote. */
internal fun savePrivateUnavailable(store:LiveOperationStore,prefix:String,body:JSONObject) {
    val receipt=JSONObject().put("status","rejected").put("http_status",409)
        .put("code","LIVE_UNCONFIGURED").put("request",JSONObject(body.toString()))
    store.save(privateUnavailableReceiptKey(prefix,body),receipt.toString())
}

/** Recommit before trusting a value that may only be visible in SharedPreferences memory. */
internal fun releasePrivateUnavailable(store:LiveOperationStore,prefix:String,body:JSONObject):Boolean {
    val key=privateUnavailableReceiptKey(prefix,body)
    val raw=store.read(key)?:return false
    val receipt=JSONObject(raw)
    check(receipt.opt("status")=="rejected" && receipt.opt("http_status")==409 &&
        receipt.opt("code")=="LIVE_UNCONFIGURED" && sameConfirmation(receipt.getJSONObject("request"),body))
    check(store.read("$prefix:session")==null && store.read("$prefix:stopping")==null)
    store.read("$prefix:confirm")?.let { check(sameConfirmation(JSONObject(it),body)) }
    store.read("$prefix:confirm-state")?.let { check(JSONObject(it).getString("key")==body.getString("idempotency_key")) }
    store.save(key,raw)
    store.remove("$prefix:confirm")
    store.remove("$prefix:quote")
    store.remove("$prefix:confirm-state")
    return true
}
