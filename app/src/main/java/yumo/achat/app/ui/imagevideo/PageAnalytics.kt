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

@Composable
internal fun TrackAnalyticsPage(
    pageName: String?,
    tracker: EventTracker,
    userId: String?,
    parameters: Map<String, Any> = emptyMap(),
    product: Boolean = false,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pageName, parameters, lifecycle, tracker, userId, product) {
        val page = pageName ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (product) tracker.trackProduct("page_view", parameters + mapOf("page_name" to page), userId)
            else tracker.track("page_view", parameters + mapOf("page_name" to page), userId)
            if (page == "subscription") {
                tracker.track("purchase_show", parameters + buildMap {
                    put("type", "subscription")
                    userId?.let { put("self_user_id", it) }
                }, userId)
            }
            if (page == "purchase") {
                tracker.track(
                    "view_store",
                    parameters + mapOf("entry_source" to (parameters["entry_source"] ?: "main")),
                    userId,
                )
            }
            awaitCancellation()
        }
    }
}


/** Live-sheet presentation is a store impression, independent of the underlying room page. */
@Composable
internal fun TrackLiveSheetExposure(sheetId: String?, tracker: EventTracker, userId: String?) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(sheetId, lifecycle, tracker, userId) {
        if (sheetId == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            tracker.track("view_store", mapOf("entry_source" to "live_gift", "store_surface" to "live_sheet"), userId)
            awaitCancellation()
        }
    }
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
