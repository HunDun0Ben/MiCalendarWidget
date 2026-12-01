package com.example.micalendarwidget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * 内容变化触发的 JobScheduler 任务不能是 persisted 的，
 * 开机 / 覆盖安装后需要重新注册一次。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        Log.i("CalendarWidget", "boot receiver action=$action")
        WidgetJob.scheduleIfNeeded(context.applicationContext)
    }
}
