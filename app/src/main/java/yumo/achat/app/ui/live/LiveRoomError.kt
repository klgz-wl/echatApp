package yumo.achat.app.ui.live

import yumo.achat.app.R

/** Only known business codes select specific copy; raw failures never reach the UI. */
internal fun liveRoomErrorResource(error: String): Int = when (error) {
    "LIVE_DISABLED", "LIVE_DRAINING", "Live media unavailable" -> R.string.live_unavailable
    else -> R.string.live_request_error
}
