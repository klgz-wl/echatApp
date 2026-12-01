package yumo.achat.app.ui.imagevideo

import org.junit.Assert.assertEquals
import org.junit.Test

class PageAnalyticsMappingTest {
    @Test fun `purchase and profile preserve their origin tab`() {
        assertEquals("live", analyticsSourceTab(2, "live"))
        assertEquals("short", analyticsSourceTab(4, "home"))
        assertEquals("short", analyticsSourceTab(2, "short"))
        assertEquals("video", analyticsSourceTab(3, "video"))
        assertEquals("image", analyticsSourceTab(1, "live"))
        assertEquals("home", analyticsSourceTab(2, "invalid"))
    }

    @Test fun `live tab has its own page identity`() {
        assertEquals("live", analyticsPageName(ImageToVideoDestination.Templates, 6, false))
    }

    @Test
    fun `template destinations map navigation to contract pages`() {
        assertEquals("home", analyticsPageName(ImageToVideoDestination.Templates, 0, false))
        assertEquals("short", analyticsPageName(ImageToVideoDestination.Templates, 4, false))
        assertEquals("video", analyticsPageName(ImageToVideoDestination.Templates, 5, false))
        assertEquals("image", analyticsPageName(ImageToVideoDestination.Templates, 1, false))
        assertEquals("purchase", analyticsPageName(ImageToVideoDestination.Templates, 2, false))
        assertEquals("profile", analyticsPageName(ImageToVideoDestination.Templates, 3, false))
    }

    @Test
    fun `secondary destinations map to stable pages`() {
        assertEquals("generation", analyticsPageName(ImageToVideoDestination.UploadPhoto, 0, false))
        assertEquals("records", analyticsPageName(ImageToVideoDestination.MyTasks, 0, false))
        assertEquals("media", analyticsPageName(ImageToVideoDestination.MyTasks, 0, true))
        assertEquals("settings", analyticsPageName(ImageToVideoDestination.EditName, 3, false))
    }
}
