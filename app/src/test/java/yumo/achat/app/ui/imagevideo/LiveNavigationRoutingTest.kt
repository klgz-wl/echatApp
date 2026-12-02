package yumo.achat.app.ui.imagevideo

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveNavigationRoutingTest {
    @Test fun `live is a distinct destination and never reuses the image identity`() {
        val route = routeFromBottomNavigation(6)
        assertEquals(6, route.selectedNavigation)
        assertEquals(ImageToVideoDestination.Templates, route.destination)
        assertEquals("live", bottomNavigationAnalyticsName(6))
    }
    @Test fun `me hides live replay entry while preserving drama history`() {
        assertEquals(false, meMenuEntries().map { it.name }.contains("LiveHistory"))
        assertEquals(true, meMenuEntries().map { it.name }.contains("WatchHistory"))
    }
    @Test fun `live checkout returns to the live source`() {
        assertEquals(BottomNavigationRoute(6,ImageToVideoDestination.Templates), restoreTopUpReturnRoute(6,"Templates"))
    }
}
