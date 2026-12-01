package com.example.micalendarwidget

import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent

class CalendarWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        manager: android.appwidget.AppWidgetManager,
        ids: IntArray
    ) {
        // 周期刷新 / 添加小部件：容器和列表一起更新
        WidgetJob.schedule(context)
        WidgetRefresher.request(context, fullRoot = true, result = goAsync())
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetJob.schedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetJob.cancel(context)
        AgendaCache.clear()
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH ->
                WidgetRefresher.request(context, fullRoot = true, result = goAsync(), forceList = true)

            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED ->
                WidgetRefresher.request(context, fullRoot = true, result = goAsync())

            // 日历数据变更：只更新列表，不动容器（日期、加号、根布局都不变）
            Intent.ACTION_PROVIDER_CHANGED ->
                WidgetRefresher.request(context, fullRoot = false, result = goAsync())

            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.example.micalendarwidget.ACTION_REFRESH"
    }
}
