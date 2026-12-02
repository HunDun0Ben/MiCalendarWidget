package com.example.micalendarwidget

import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.util.Log

/** 直接打开澎湃 OS / 小米日历，避免出现“笔记 / Google”选择框。 */
object CalendarLauncher {
    private const val TAG = "CalendarWidget"

    private val candidates = listOf(
        ComponentName("com.android.calendar", "com.android.calendar.homepage.AllInOneActivity"),
        ComponentName("com.xiaomi.calendar", "com.xiaomi.calendar.homepage.AllInOneActivity"),
        ComponentName("com.miui.calendar", "com.miui.calendar.AllInOneActivity")
    )

    fun calendarComponent(context: Context): ComponentName {
        for (candidate in candidates) {
            if (exists(context, candidate)) {
                Log.i(TAG, "calendar component=$candidate (explicit)")
                return candidate
            }
        }

        // Android 11+ 需要 <queries> 才能看到其它应用，见 AndroidManifest。
        val byCategory = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)
        context.packageManager.queryIntentActivities(byCategory, 0)
            .firstOrNull()
            ?.let {
                val component = ComponentName(it.activityInfo.packageName, it.activityInfo.name)
                Log.i(TAG, "calendar component=$component (APP_CALENDAR)")
                return component
            }

        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        context.packageManager.queryIntentActivities(launcher, 0)
            .firstOrNull { it.activityInfo.packageName.contains("calendar", ignoreCase = true) }
            ?.let {
                val component = ComponentName(it.activityInfo.packageName, it.activityInfo.name)
                Log.i(TAG, "calendar component=$component (launcher scan)")
                return component
            }

        Log.w(TAG, "no calendar app visible, falling back to MainActivity")
        return ComponentName(context, MainActivity::class.java)
    }

    private fun calendarPackage(context: Context): String? =
        calendarComponent(context).packageName.takeIf { it != context.packageName }

    fun homeIntent(context: Context): Intent =
        Intent(Intent.ACTION_MAIN)
            .setComponent(calendarComponent(context))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun todayIntent(context: Context, todayStartMillis: Long): Intent =
        Intent(Intent.ACTION_VIEW)
            .setData(dayUri(todayStartMillis))
            .setComponent(calendarComponent(context))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun insertEventIntent(context: Context): Intent {
        val pkg = calendarPackage(context) ?: return homeIntent(context)
        val intent = Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .setPackage(pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val matches = context.packageManager.queryIntentActivities(intent, 0)
        if (matches.size == 1) {
            val info = matches[0].activityInfo
            if (info != null) {
                return intent.setComponent(ComponentName(info.packageName, info.name))
            }
        }
        return homeIntent(context)
    }

    /** 基础 Intent，具体日期由 RemoteViews 的 fill-in Intent 补充。 */
    fun dayBaseIntent(context: Context): Intent =
        Intent(Intent.ACTION_VIEW)
            .setComponent(calendarComponent(context))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun listTemplateIntent(context: Context): Intent {
        val pkg = calendarPackage(context) ?: return dayBaseIntent(context)
        val probe = Intent(Intent.ACTION_VIEW, dayUri(0L)).setPackage(pkg)
        val matches = context.packageManager.queryIntentActivities(probe, 0)
        return if (matches.size == 1) {
            Intent(Intent.ACTION_VIEW)
                .setPackage(pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            dayBaseIntent(context)
        }
    }

    fun dayUri(timeMillis: Long) =
        CalendarContract.CONTENT_URI.buildUpon()
            .appendPath("time")
            .appendPath(timeMillis.toString())
            .build()

    fun dayFillInIntent(timeMillis: Long): Intent =
        Intent().setData(dayUri(timeMillis))

    fun eventFillInIntent(
        context: Context,
        event: CalendarEvent,
        fallbackMillis: Long
    ): Intent {
        val eventUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id)
        val pkg = calendarPackage(context)
        if (pkg != null) {
            val probe = Intent(Intent.ACTION_VIEW, eventUri).setPackage(pkg)
            if (context.packageManager.queryIntentActivities(probe, 0).size == 1) {
                return Intent()
                    .setData(eventUri)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.start)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end)
            }
        }
        return dayFillInIntent(fallbackMillis)
    }

    private fun exists(context: Context, component: ComponentName): Boolean = try {
        context.packageManager.getActivityInfo(component, 0)
        true
    } catch (t: Throwable) {
        Log.d(TAG, "calendar candidate $component not visible: ${t.javaClass.simpleName}")
        false
    }
}
