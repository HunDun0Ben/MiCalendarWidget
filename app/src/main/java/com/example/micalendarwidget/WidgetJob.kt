package com.example.micalendarwidget

import android.appwidget.AppWidgetManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.provider.CalendarContract
import android.util.Log

/**
 * 用 JobScheduler 的“内容变化触发”来监听日历。
 *
 * 广播会被 MIUI Greezer 拦掉，但 JobScheduler 由系统负责唤醒进程，
 * 不需要应用常驻。任务本身是持久的，每次日历写库都会再次触发。
 */
object WidgetJob {
    private const val TAG = "CalendarWidget"
    private const val JOB_ID = 0x0CA1

    fun hasWidgets(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(
            ComponentName(context, CalendarWidgetProvider::class.java)
        )
        return ids.isNotEmpty()
    }

    fun scheduleIfNeeded(context: Context) {
        if (hasWidgets(context)) {
            schedule(context)
        } else {
            cancel(context)
        }
    }

    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return

        val info = try {
            JobInfo.Builder(JOB_ID, ComponentName(context, CalendarJobService::class.java))
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(
                        CalendarContract.CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
                    )
                )
                .setTriggerContentUpdateDelay(0L)
                .setTriggerContentMaxDelay(1_000L)
                .build()
        } catch (t: Throwable) {
            Log.w(TAG, "build job info failed", t)
            return
        }

        val result = try {
            scheduler.schedule(info)
        } catch (t: Throwable) {
            Log.w(TAG, "schedule job failed", t)
            return
        }
        Log.i(TAG, "job scheduled result=$result")
    }

    fun cancel(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        try {
            scheduler.cancel(JOB_ID)
            Log.i(TAG, "job canceled")
        } catch (t: Throwable) {
            Log.w(TAG, "cancel job failed", t)
        }
    }
}
