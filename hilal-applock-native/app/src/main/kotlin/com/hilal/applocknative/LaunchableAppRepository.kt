package com.hilal.applocknative

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import java.util.Locale

internal data class LaunchableApp(
    val packageName: String,
    val title: String,
    val icon: Drawable,
    val isSystem: Boolean,
)

internal class LaunchableAppRepository(private val context: Context) {
    fun load(): List<LaunchableApp> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return context.packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            .asSequence()
            .map { it.activityInfo.applicationInfo }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .map(::toLaunchableApp)
            .sortedWith(compareBy<LaunchableApp>({ it.isSystem }, { it.title.lowercase(Locale.ROOT) }))
            .toList()
    }

    private fun toLaunchableApp(info: ApplicationInfo) = LaunchableApp(
        packageName = info.packageName,
        title = context.packageManager.getApplicationLabel(info).toString(),
        icon = context.packageManager.getApplicationIcon(info),
        isSystem = info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
    )
}
