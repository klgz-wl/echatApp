package yumo.achat.app.ui.imagevideo

/** Account/controller scoped, intentionally independent of expiring grant or resolved media URL. */
internal class DramaPlaybackEventSession {
    private var key: Pair<String, Long>? = null
    private var viewId = java.util.UUID.randomUUID().toString()
    private var summarized = false
    private var context: Map<String, Any> = emptyMap()
    private var started = false
    private var ended = false
    private var playingSince: Long? = null
    private var watched = 0L
    fun identity(episodeId: String, replay: Long): String { move(episodeId,replay); return viewId }
    fun capture(properties: Map<String,Any>) { if(context.isEmpty())context=properties.toMap() }
    fun finish(episodeId:String,replay:Long,now:Long):Map<String,Any>? {
        if(key != (episodeId to replay) || !started || summarized)return null
        val duration=watchDurationMs(episodeId,replay,now)
        playing(episodeId,replay,false,now);summarized=true
        return context + mapOf("play_session_id" to viewId,"watch_duration_ms" to duration,"completed" to ended,"is_started" to true)
    }
    fun playing(episodeId: String, replay: Long, value: Boolean, now: Long) {
        move(episodeId, replay)
        if (value) { if (playingSince == null) playingSince = now }
        else { playingSince?.let { watched += (now - it).coerceAtLeast(0) }; playingSince = null }
    }
    fun watchDurationMs(episodeId: String, replay: Long, now: Long): Long {
        move(episodeId, replay)
        return watched + (playingSince?.let { (now - it).coerceAtLeast(0) } ?: 0)
    }
    fun started(episodeId: String, replay: Long): Boolean {
        move(episodeId, replay)
        if (started) return false
        started = true
        return true
    }
    fun ended(episodeId: String, replay: Long): Boolean {
        move(episodeId, replay)
        if (ended) return false
        ended = true
        return true
    }
    private fun move(episodeId: String, replay: Long) {
        if (key != (episodeId to replay)) { key = episodeId to replay; viewId=java.util.UUID.randomUUID().toString(); summarized=false;context=emptyMap(); started = false; ended = false; playingSince = null; watched = 0 }
    }
}

internal fun dramaEpisodeSelectionType(from: Int, to: Int): String = when {
    from < 0 || to < 0 -> "unknown"
    to == from + 1 -> "next"
    to < from -> "previous"
    else -> "skip"
}

/** Visible-page segments are independent of whether media ever started. */
internal class DramaVisiblePageSession {
    private var visibleSince: Long? = null
    fun resume(now: Long) { if (visibleSince == null) visibleSince = now }
    fun leave(now: Long): Long? {
        val start = visibleSince ?: return null
        visibleSince = null
        return (now - start).coerceAtLeast(0)
    }
}
