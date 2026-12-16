package yumo.achat.app.ui.imagevideo

import org.junit.Assert.assertEquals
import org.junit.Test

class PageAnalyticsMappingTest {
    @Test fun `same presentation reports once across readiness refresh and foreground restoration`() {
        val visit=PageImpressionLatch()
        assertEquals(true,visit.accept())
        assertEquals(false,visit.accept())
        assertEquals(false,visit.accept())
        assertEquals(true,PageImpressionLatch().accept())
    }
    @Test fun `profile flow keeps first source through children and new visit accepts new source`() {
        val first=acceptProfileEntrySource(null,"live_home_setting")
        assertEquals("live_home_setting",acceptProfileEntrySource(first,"profile_vip"))
        assertEquals("live_home_setting",acceptProfileEntrySource(first,"profile_coin"))
        assertEquals("video_home_setting",acceptProfileEntrySource(null,"video_home_setting"))
    }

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
    @Test fun `profile buttons retain first origin and distinguish zero wallet from unknown`() {
        val fields=profileButtonProperties("profile_coin", "live_home_setting", 0)
        assertEquals("profile_coin",fields["source"])
        assertEquals("live_home_setting",fields["origin_source"])
        assertEquals(0L,fields["current_coin"])
        assertEquals(false,profileButtonProperties("profile_coin", "live_home_setting").containsKey("current_coin"))
    }
}
