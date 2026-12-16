package yumo.achat.app.ui.live

/** One card impression per actual page visit; background and refresh do not reset it. */
internal class LiveCardExposure {
 private val seen=mutableSetOf<String>()
 fun claim(id:String, visibleArea:Double, fullArea:Double):Boolean =
  fullArea>0 && visibleArea.isFinite() && fullArea.isFinite() && visibleArea/fullArea>=.5 && seen.add(id)
 fun endVisit(){seen.clear()}
}
