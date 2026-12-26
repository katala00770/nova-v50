package com.nova.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Periodic alarm & connectivity check receiver for Anti-Theft Offline Auto-Wallpaper.
 */
class AntiTheftReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_CHECK = "com.nova.app.ANTI_THEFT_CHECK"
    }

    override fun onReceive(ctx: Context, intent: Intent?) {
        val pending = goAsync()
        Thread {
            try {
                AntiTheftManager.registerNetworkMonitor(ctx)
                AntiTheftManager.checkNow(ctx)
            } catch (_: Throwable) {
            } finally {
                try { pending.finish() } catch (_: Throwable) {}
            }
        }.start()
    }
}
