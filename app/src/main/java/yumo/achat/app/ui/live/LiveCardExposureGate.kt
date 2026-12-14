package yumo.achat.app.ui.live

/** Continuous clipped visibility; losing half-area visibility resets the dwell clock. */
internal class LiveCardExposureGate {
 private val since=mutableMapOf<String,Long>()
 private val emitted=mutableSetOf<String>()
 fun sample(fractions:Map<String,Double>,now:Long):Map<String,Long> {
  val eligible=fractions.filterValues {it>=0.5}.keys
  since.keys.retainAll(eligible)
  val ready=mutableMapOf<String,Long>()
  eligible.forEach {id->
   val start=since.getOrPut(id){now}
   if(now-start>=300&&emitted.add(id))ready[id]=now-start
  }
  return ready
 }
 fun reset(){since.clear();emitted.clear()}
}
