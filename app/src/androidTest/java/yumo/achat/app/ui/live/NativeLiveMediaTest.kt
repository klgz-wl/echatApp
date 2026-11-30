package yumo.achat.app.ui.live

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class NativeLiveMediaTest {
 @Test fun pauseSynchronouslyReleasesAndRejectsRetainedTarget() {
  val instrumentation=InstrumentationRegistry.getInstrumentation()
  instrumentation.runOnMainSync {
   val view=LiveVideoLayers(instrumentation.targetContext)
   val target=LiveMediaTarget("file:///not-opened-until-surface.mp4",1)
   view.foreground(true);view.show(target,false,false)
   assertEquals(1,view.childCount)
   view.foreground(false)
   assertEquals(0,view.childCount)
   view.foreground(true);view.show(target,false,false)
   assertEquals(0,view.childCount)
   view.show(target.copy(version=2),false,false)
   assertEquals(1,view.childCount)
   view.show(null,false,false)
   assertEquals(0,view.childCount)
   view.dispose()
  }
 }
 @Test fun replacingUnrenderedTargetsNeverAccumulatesPlayers() {
  val instrumentation=InstrumentationRegistry.getInstrumentation()
  instrumentation.runOnMainSync {
   val view=LiveVideoLayers(instrumentation.targetContext)
   view.foreground(true)
   for(version in 1L..20L){view.show(LiveMediaTarget("file:///not-opened.mp4",version),false,false);assertEquals(1,view.childCount)}
   view.dispose();assertEquals(0,view.childCount)
  }
 }
}
