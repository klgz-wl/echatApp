package yumo.achat.app.ui.imagevideo

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Owned by a screen visit, so lazy disposal never causes duplicate impressions. */
internal class DramaExposureGate {
    private val sent = mutableSetOf<String>()
    fun claim(key: String, visible: Boolean, resumed: Boolean, enabled: Boolean): Boolean =
        visible && resumed && enabled && sent.add(key)
}

internal fun Modifier.dramaExposure(
    gate: DramaExposureGate,
    key: String,
    name: String,
    properties: Map<String, Any>,
    enabled: Boolean = true,
): Modifier = composed {
    val analytics = LocalDramaAnalytics.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var visible by remember { mutableStateOf(false) }
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(gate, key, visible, resumed, enabled) {
        if (gate.claim(key, visible, resumed, enabled)) analytics.event(name, properties)
    }
    this.onGloballyPositioned {
        val bounds = it.boundsInWindow()
        visible = it.isAttached && bounds.width > 0f && bounds.height > 0f
    }
}
