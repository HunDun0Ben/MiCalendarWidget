package com.example.micalendarwidget

import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.annotation.ColorRes
import androidx.annotation.IdRes
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.ZoneId

class CalendarWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        CalendarViewsFactory(applicationContext)
}

private class CalendarViewsFactory(private val context: Context) :
    RemoteViewsService.RemoteViewsFactory {

    private sealed interface Row {
        data class Header(val date: LocalDate) : Row
        data class Event(val date: LocalDate, val event: CalendarEvent) : Row
        object EmptyToday : Row
    }

    @Volatile
    private var rows: List<Row> = emptyList()

    @Volatile
    private var currentToday: LocalDate = LocalDate.now(ZoneId.systemDefault())

    override fun onCreate() = Unit

    /**
     * 刚刷新过（[FRESH_MS] 内）就直接用缓存，避免桌面绑定后再查一次；
     * 否则说明缓存可能已经过期（MIUI 可能把广播吞掉了），现场做一次
     * 增量校验，保证绝不会显示旧数据。
     */
    override fun onDataSetChanged() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val cached = AgendaCache.get()
        val usable = cached != null &&
            cached.today == today &&
            cached.zoneId == zone.id &&
            AgendaCache.ageMs() < FRESH_MS
        val snapshot = if (usable) {
            cached
        } else {
            CalendarRepository.refreshSnapshot(context, cached).also { AgendaCache.put(it) }
        }
        currentToday = today
        rows = buildRows(snapshot)
    }

    override fun onDestroy() {
        rows = emptyList()
    }

    override fun getCount(): Int = rows.size

    override fun getViewAt(position: Int): RemoteViews {
        val row = rows.getOrNull(position)
            ?: return RemoteViews(context.packageName, R.layout.widget_empty_state)

        return when (row) {
            is Row.Header -> RemoteViews(context.packageName, R.layout.widget_day_header).apply {
                setTextViewText(R.id.day_title, CalendarRepository.futureDayTitle(row.date))
                val dayStartMillis = row.date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                setOnClickFillInIntent(
                    R.id.day_title,
                    CalendarLauncher.dayFillInIntent(dayStartMillis)
                )
            }

            is Row.Event -> RemoteViews(context.packageName, R.layout.widget_event_row).apply {
                val event = row.event
                val state = CalendarRepository.temporalState(event, row.date, currentToday)

                val titleColorRes = if (state == EventTemporalState.PAST) {
                    R.color.widget_past_text
                } else {
                    R.color.widget_text
                }
                val startColorRes = when (state) {
                    EventTemporalState.ONGOING -> R.color.widget_accent
                    EventTemporalState.PAST -> R.color.widget_past_text
                    EventTemporalState.UPCOMING -> R.color.widget_time
                }
                val endColorRes = if (state == EventTemporalState.PAST) {
                    R.color.widget_past_text
                } else {
                    R.color.widget_muted
                }

                setTextViewText(R.id.event_time_start, CalendarRepository.startText(event))
                setTextColorResource(R.id.event_time_start, startColorRes)

                val end = CalendarRepository.endText(event)
                if (end.isBlank()) {
                    setViewVisibility(R.id.event_time_end, View.GONE)
                } else {
                    setViewVisibility(R.id.event_time_end, View.VISIBLE)
                    setTextViewText(R.id.event_time_end, end)
                    setTextColorResource(R.id.event_time_end, endColorRes)
                }
                setTextViewText(R.id.event_title, event.title)
                setTextColorResource(R.id.event_title, titleColorRes)
                setInt(R.id.event_color, "setColorFilter", event.color)
                val clickMillis = if (event.allDay) {
                    row.date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                } else {
                    event.start
                }
                setOnClickFillInIntent(
                    R.id.event_row,
                    CalendarLauncher.eventFillInIntent(context, event, clickMillis)
                )
            }

            Row.EmptyToday -> RemoteViews(context.packageName, R.layout.widget_empty_state)
        }
    }

    /**
     * API 31+ 下传递颜色资源 ID 而非硬编码 ARGB，让桌面切换深浅色模式时
     * 自动按当前主题重新解析颜色，同时覆盖 ListView 复用带来的旧状态。
     */
    private fun RemoteViews.setTextColorResource(@IdRes viewId: Int, @ColorRes colorRes: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setColorStateList(viewId, "setTextColor", colorRes)
        } else {
            setTextColor(viewId, ContextCompat.getColor(context, colorRes))
        }
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 3

    override fun hasStableIds(): Boolean = true

    /**
     * 稳定的 itemId：内容不变的行 id 不变，桌面重绑列表时不会把滚动位置弹回顶部。
     */
    override fun getItemId(position: Int): Long = when (val row = rows.getOrNull(position)) {
        is Row.Header -> row.date.toEpochDay() or HEADER_BIT
        is Row.Event -> stableId(row.event.signature)
        else -> 0L
    }

    private fun buildRows(snapshot: AgendaSnapshot): List<Row> {
        val days = snapshot.days
        if (days.isEmpty()) return listOf(Row.EmptyToday)

        val result = ArrayList<Row>()
        val today = days.first()
        if (today.events.isEmpty()) {
            result += Row.EmptyToday
        } else {
            today.events.forEach { result += Row.Event(today.date, it) }
        }
        for (group in days.drop(1)) {
            result += Row.Header(group.date)
            group.events.forEach { result += Row.Event(group.date, it) }
        }
        return result
    }

    private fun stableId(key: String): Long {
        var hash = FNV_OFFSET
        for (ch in key) {
            hash = hash xor ch.code.toLong()
            hash *= FNV_PRIME
        }
        return hash or EVENT_BIT
    }

    private companion object {
        /** 缓存有效期：覆盖“广播刷新 → 桌面绑定”这几十毫秒。 */
        const val FRESH_MS = 3_000L
        const val HEADER_BIT = 1L shl 62
        const val EVENT_BIT = 1L shl 63
        const val FNV_OFFSET = -0x340d631b7bdddcdbL
        const val FNV_PRIME = 0x100000001b3L
    }
}
