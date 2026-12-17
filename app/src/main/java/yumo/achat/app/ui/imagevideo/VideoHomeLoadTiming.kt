package yumo.achat.app.ui.imagevideo

/** All inputs use elapsedRealtime; cached requests cannot add time from an earlier page. */
internal fun videoHomeLoadDuration(enteredAt: Long, requestStartedAt: Long?, renderedAt: Long): Long =
    (renderedAt - maxOf(enteredAt, requestStartedAt ?: enteredAt)).coerceAtLeast(0)
