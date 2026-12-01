package yumo.achat.app.ui.imagevideo

import org.junit.Assert.*
import org.junit.Test

class DramaPlaybackEventSessionTest {
    @Test fun `manual next excludes previous and skipped episodes`() {
        assertEquals("next", dramaEpisodeSelectionType(1, 2))
        assertEquals("previous", dramaEpisodeSelectionType(2, 1))
        assertEquals("skip", dramaEpisodeSelectionType(1, 3))
        assertEquals("unknown", dramaEpisodeSelectionType(-1, 2))
    }
    @Test fun `buffering resume and grant refresh do not repeat play or completion`() {
        val session = DramaPlaybackEventSession()
        assertTrue(session.started("e1", 0))
        assertFalse(session.started("e1", 0))
        assertTrue(session.ended("e1", 0))
        assertFalse(session.ended("e1", 0))
    }
    @Test fun `watch duration excludes buffering paused and disposed time`() {
        val session = DramaPlaybackEventSession()
        session.playing("e1", 0, true, 100)
        session.playing("e1", 0, false, 400)
        session.playing("e1", 0, true, 1000)
        session.playing("e1", 0, false, 1200)
        assertEquals(500L, session.watchDurationMs("e1", 0, 9000))
    }
    @Test fun `next episode manual return and explicit replay each get a new play`() {
        val session = DramaPlaybackEventSession()
        assertTrue(session.started("e1", 0))
        assertTrue(session.started("e2", 0))
        assertTrue(session.started("e1", 0))
        assertTrue(session.started("e1", 1))
    }
    @Test fun `view identity survives renewal but changes for episode return and replay`() {
        val session=DramaPlaybackEventSession()
        val first=session.identity("a",0)
        assertEquals(first,session.identity("a",0))
        assertNotEquals(first,session.identity("b",0))
        val returned=session.identity("a",0)
        assertNotEquals(first,returned)
        assertNotEquals(returned,session.identity("a",1))
    }
    @Test fun `summary finalizes actual playing once without URL disposal dependency`() {
        val session=DramaPlaybackEventSession()
        session.started("a",0);session.playing("a",0,true,100)
        val summary=session.finish("a",0,600)!!
        assertEquals(500L,summary["watch_duration_ms"])
        assertEquals(true,summary["is_started"]);assertEquals(false,summary["completed"])
        assertNull(session.finish("a",0,900))
    }
}
