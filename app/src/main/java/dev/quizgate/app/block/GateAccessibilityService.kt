package dev.quizgate.app.block

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import dev.quizgate.app.QuizGateApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The primary detector. It only listens to window-state changes and cannot read window content,
 * so it is event-driven and uses almost no battery.
 */
class GateAccessibilityService : AccessibilityService(), ForegroundDetector {
    override val kind = ForegroundDetector.Kind.ACCESSIBILITY

    private var listener: ((String) -> Unit)? = null
    private val controller get() = (application as QuizGateApp).container.blockController

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Delayed callbacks pause while the phone sleeps, so check expiry again on wake.
            controller.recheck()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        _connected.value = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        start(controller::onForeground)
        controller.detectorStarted(kind)
        // Only one detector runs at a time.
        UsagePollingService.stop(this)
    }

    override fun start(onForeground: (packageName: String) -> Unit) {
        listener = onForeground
    }

    override fun stop() {
        listener = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        listener?.invoke(pkg)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        stop()
        _connected.value = false
        controller.detectorStopped(kind)
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: IllegalArgumentException) {
        }
        super.onDestroy()
        val app = application as QuizGateApp
        app.container.scope.launch { UsagePollingService.startIfWanted(app) }
    }

    companion object {
        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()
    }
}
