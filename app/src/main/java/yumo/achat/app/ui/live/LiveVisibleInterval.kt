package yumo.achat.app.ui.live

/** An active RESUMED interval owns exactly one leave, even when disposal follows backgrounding. */
internal class LiveVisibleInterval {
 private var start:Long?=null
 fun resume(now:Long){if(start==null)start=now}
 fun leave(now:Long):Long? {
  val since=start?:return null
  start=null
  return (now-since).coerceAtLeast(0)
 }
}
