package dev.quizgate.app.block

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Restarts the fallback detector after a reboot. The accessibility service is restarted by the
 * system. A reboot ends every unlock and cooldown through the boot count, so nothing to clear.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        Thread {
            try {
                UsagePollingService.startIfWanted(context)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
