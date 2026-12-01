package com.example.micalendarwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

/**
 * 所有刷新都走这里，保证同一时刻只有一个刷新线程，
 * 并且连续到来的多条广播会合并成一次尾随执行。
 */
object WidgetRefresher {
    private const val TAG = "CalendarWidget"
    private const val REQUEST_ADD = 301
    private const val REQUEST_PERMISSION = 302
    private const val REQUEST_REFRESH = 303
    private const val REQUEST_ROW = 304

    /** 合并同一批广播用的窗口，只有几十毫秒，用户感知不到。 */
    private const val SETTLE_MS = 40L

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "widget-refresh").apply { isDaemon = true }
    }
    private val lock = Any()
    private var workerRunning = false
    private var pending = false
    private var pendingFullRoot = false
    private var pendingForceList = false
    private val finishers = ArrayList<BroadcastReceiver.PendingResult>()
    private val completions = ArrayList<() -> Unit>()

    fun request(
        context: Context,
        fullRoot: Boolean,
        result: BroadcastReceiver.PendingResult? = null,
        forceList: Boolean = false,
        onDone: (() -> Unit)? = null
    ) {
        synchronized(lock) {
            pending = true
            if (fullRoot) pendingFullRoot = true
            if (forceList) pendingForceList = true
            if (result != null) finishers.add(result)
            if (onDone != null) completions.add(onDone)
            if (workerRunning) return
            workerRunning = true
        }
        val app = context.applicationContext
        executor.execute { drain(app) }
    }

    private fun drain(context: Context) {
        var toFinish: Pair<List<BroadcastReceiver.PendingResult>, List<() -> Unit>>? = null
        try {
            Thread.sleep(SETTLE_MS)
            while (true) {
                val requestFlags = synchronized(lock) {
                    if (!pending) {
                        toFinish = detachCallbacksLocked()
                        null
                    } else {
                        pending = false
                        val full = pendingFullRoot
                        val force = pendingForceList
                        pendingFullRoot = false
                        pendingForceList = false
                        full to force
                    }
                } ?: break

                val (fullRoot, forceList) = requestFlags
                try {
                    refresh(context, fullRoot, forceList)
                } catch (t: Throwable) {
                    Log.e(TAG, "refresh failed", t)
                }
                Thread.sleep(SETTLE_MS)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "refresh worker crashed", t)
            toFinish = synchronized(lock) { detachCallbacksLocked() }
        }
        toFinish?.let { (results, callbacks) ->
            results.forEach { runCatching { it.finish() } }
            callbacks.forEach { runCatching { it() } }
        }
    }

    private fun detachCallbacksLocked(): Pair<List<BroadcastReceiver.PendingResult>, List<() -> Unit>> {
        workerRunning = false
        val results = if (finishers.isNotEmpty()) {
            finishers.toList().also { finishers.clear() }
        } else {
            emptyList()
        }
        val callbacks = if (completions.isNotEmpty()) {
            completions.toList().also { completions.clear() }
        } else {
            emptyList()
        }
        return results to callbacks
    }

    private fun refresh(context: Context, fullRoot: Boolean, forceList: Boolean) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(
            ComponentName(context, CalendarWidgetProvider::class.java)
        )
        if (ids.isEmpty()) return

        if (!CalendarRepository.hasPermission(context)) {
            ids.forEach { updateContainer(context, manager, it) }
            return
        }

        val previous = AgendaCache.get()
        val snapshot = CalendarRepository.refreshSnapshot(context, previous, force = fullRoot)
        val changed = snapshot != previous
        AgendaCache.put(snapshot)

        Log.i(
            TAG,
            "refresh src=${source(fullRoot)} changed=$changed forceList=$forceList " +
                "days=${snapshot.days.size} end=${snapshot.windowEnd} wide=${snapshot.needsWideScan}"
        )

        if (fullRoot) {
            ids.forEach { updateContainer(context, manager, it) }
        }
        if (changed || forceList) {
            // 内容、时区、今日时间状态变化或手动刷新时让桌面重绑列表
            ids.forEach { manager.notifyAppWidgetViewDataChanged(it, R.id.widget_list) }
        }
    }

    private fun source(fullRoot: Boolean) = if (fullRoot) "container" else "data"

    private fun updateContainer(context: Context, manager: AppWidgetManager, id: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_calendar)
        val todayDate = today()
        views.setTextViewText(R.id.widget_date, CalendarRepository.headerDateText(todayDate))
        views.setTextViewText(R.id.widget_weekday, CalendarRepository.headerWeekdayText(todayDate))
        views.setOnClickPendingIntent(
            R.id.widget_add,
            activityPending(context, REQUEST_ADD, CalendarLauncher.homeIntent(context))
        )
        // 点击顶部日期区域立即刷新
        views.setOnClickPendingIntent(R.id.widget_header, refreshPending(context))

        val granted = CalendarRepository.hasPermission(context)
        views.setViewVisibility(R.id.widget_message_box, if (granted) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.widget_list, if (granted) View.VISIBLE else View.GONE)

        if (granted) {
            val adapter = Intent(context, CalendarWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_list, adapter)
            views.setPendingIntentTemplate(R.id.widget_list, rowPending(context))
        } else {
            views.setTextViewText(R.id.widget_message, "需要读取日历权限以展示日程")
            views.setOnClickPendingIntent(
                R.id.widget_message_box,
                activityPending(context, REQUEST_PERMISSION, Intent(context, MainActivity::class.java))
            )
        }

        manager.updateAppWidget(id, views)
    }

    private fun today(): LocalDate = LocalDate.now(ZoneId.systemDefault())

    private fun refreshPending(context: Context): PendingIntent {
        val intent = Intent(context, CalendarWidgetProvider::class.java)
            .setAction(CalendarWidgetProvider.ACTION_REFRESH)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_REFRESH,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun rowPending(context: Context): PendingIntent =
        activityPending(context, REQUEST_ROW, CalendarLauncher.dayBaseIntent(context), mutable = true)

    private fun activityPending(
        context: Context,
        requestCode: Int,
        intent: Intent,
        mutable: Boolean = false
    ): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(context, requestCode, intent, flags)
    }
}
