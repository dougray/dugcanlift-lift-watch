package com.dugcanlift.liftwear

import android.content.ComponentName
import android.content.Context
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester

/** Tells the watch face its complication has something new to say. */
fun interface ComplicationRefresher { fun refresh() }

/** Does nothing: a unit test's refresher, and a container's when no complication is wanted. */
object NoRefresh : ComplicationRefresher { override fun refresh() = Unit }

/**
 * Asks the system to re-read every LIFT Today complication on any face. The service is named by
 * its class name here and declared in the manifest by the complication task; a failed request is
 * never the lifter's problem, so nothing escapes this call.
 */
class SystemComplicationRefresher(context: Context) : ComplicationRefresher {
    private val app = context.applicationContext
    override fun refresh() {
        runCatching {
            ComplicationDataSourceUpdateRequester
                .create(app, ComponentName(app.packageName, SERVICE_CLASS))
                .requestUpdateAll()
        }
    }

    companion object { const val SERVICE_CLASS = "com.dugcanlift.liftwear.LiftTodayComplicationService" }
}
