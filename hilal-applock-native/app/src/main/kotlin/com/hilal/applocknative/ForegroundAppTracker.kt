package com.hilal.applocknative

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build

internal class ForegroundAppTracker(context: Context) {
    private val usageStats =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    private var lastResumeTimestamp = 0L

    fun latestPackage(): String? {
        val now = System.currentTimeMillis()
        val events = usageStats.queryEvents((now - QUERY_WINDOW_MS).coerceAtLeast(0L), now)
        val event = UsageEvents.Event()
        var latestPackage: String? = null
        var latestTimestamp = lastResumeTimestamp

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.isActivityResume() && event.timeStamp >= latestTimestamp) {
                latestPackage = event.packageName
                latestTimestamp = event.timeStamp
            }
        }

        if (latestPackage != null) lastResumeTimestamp = latestTimestamp
        return latestPackage
    }

    private fun UsageEvents.Event.isActivityResume(): Boolean =
        eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                eventType == UsageEvents.Event.MOVE_TO_FOREGROUND)

    private companion object {
        const val QUERY_WINDOW_MS = 10_000L
    }
}
