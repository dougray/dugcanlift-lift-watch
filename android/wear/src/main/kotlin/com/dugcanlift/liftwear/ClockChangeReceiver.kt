package com.dugcanlift.liftwear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The watch's clock or timezone changed. The complication's "next midnight" entry is an absolute
 * instant worked out in the old zone (or the old, wrong clock), so without this a flight to another
 * zone, or a clock that corrects after boot, leaves the wrong day on the face until something else
 * happens to refresh it. Both actions are system broadcasts and need no permission.
 */
class ClockChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_TIME_CHANGED && intent.action != Intent.ACTION_TIMEZONE_CHANGED) return
        (refresher ?: { SystemComplicationRefresher(context).refresh() }).invoke()
    }

    companion object {
        /** A test's stand-in for the system refresher. */
        internal var refresher: (() -> Unit)? = null
    }
}
