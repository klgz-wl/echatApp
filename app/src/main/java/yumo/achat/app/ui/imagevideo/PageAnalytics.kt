package yumo.achat.app.ui.imagevideo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import yumo.achat.core.analytics.EventTracker

internal fun analyticsPageName(
    destination: ImageToVideoDestination,
    selectedNavigation: Int,
    hasSelectedResult: Boolean,
): String? = when (destination) {
    ImageToVideoDestination.Templates -> when (selectedNavigation) {
        0 -> "home"
        4 -> "short"
        5 -> "video"
        6 -> "live"
        1 -> "image"
        2 -> "purchase"
        3 -> "profile"
        else -> null
    }
    ImageToVideoDestination.UploadPhoto -> "generation"
    ImageToVideoDestination.MyTasks -> if (hasSelectedResult) "media" else "records"
    ImageToVideoDestination.EditName -> "settings"
    ImageToVideoDestination.Subscription -> "subscription"
    ImageToVideoDestination.ShortDramaPlayer -> "short_drama_player"
    ImageToVideoDestination.Feedback -> null
}

/** One impression for a rendered, foreground presentation; readiness/background do not create visits. */
@Composable
internal fun TrackAnalyticsPage(
    pageName: String?, tracker: EventTracker, userId: String?,
    parameters: Map<String, Any> = emptyMap(), product: Boolean = false,
    ready: Boolean = true, visitId: String? = pageName,
) {
    val event = when(pageName) { "profile" -> "profile_view"; "purchase" -> "coin_purchase_view"; else -> null }
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val started=androidx.compose.runtime.remember(visitId,userId) { System.currentTimeMillis() }
    val latch=androidx.compose.runtime.remember(visitId,userId) { PageImpressionLatch() }
    LaunchedEffect(event,visitId,userId,tracker,lifecycle,ready,parameters) {
        if(event == null || !ready) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            if(latch.accept()) tracker.trackProduct(event,parameters + mapOf("load_duration" to System.currentTimeMillis()-started,
                "page_name" to if(pageName == "purchase") "coin_purchase" else "profile","page_variant" to "normal"),userId)
            awaitCancellation()
        }
    }
}
internal class PageImpressionLatch {
    private var reported=false
    fun accept(): Boolean = if(reported) false else { reported=true;true }
}
internal fun acceptProfileEntrySource(current: String?, candidate: String): String = current ?: candidate

/** Loaded coin catalog in an actual live recharge sheet; gift panels own different events. */
@Composable
internal fun TrackLiveSheetExposure(sheetId: String?, tracker: EventTracker, userId: String?, ready: Boolean = false,
    parameters: Map<String,Any> = emptyMap()) {
    TrackAnalyticsPage(if(sheetId != null) "purchase" else null,tracker,userId,
        parameters + mapOf("source" to "live_room"),ready=ready && sheetId != null,visitId=sheetId)
}

internal val LocalLiveSource = androidx.compose.runtime.staticCompositionLocalOf { "home" }

/** Purchase/Profile are destinations, while source is the content tab that led there. */
internal fun analyticsSourceTab(navigation: Int, previousSource: String): String = when (navigation) {
    0 -> "home"
    5 -> "video"
    6 -> "live"
    4 -> "short"
    1 -> "image"
    else -> previousSource.takeIf { it in setOf("home", "video", "live", "image", "short") } ?: "home"
}

internal fun profileButtonProperties(button: String, origin: String?, knownBalance: Long? = null): Map<String, Any> = buildMap {
    put("source", button)
    put("page_name", "profile")
    put("page_variant", "normal")
    origin?.let { put("origin_source", it) }
    knownBalance?.let { put("current_coin", it) }
}
