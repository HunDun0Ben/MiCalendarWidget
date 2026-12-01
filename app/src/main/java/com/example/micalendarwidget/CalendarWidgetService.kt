package com.example.micalendarwidget

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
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
        val today = LocalDate.now(ZoneId.systemDefault())
        val cached = AgendaCache.get()
        val usable = cached != null &&
            cached.today == today &&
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
                setTextViewText(R.id.day_title, CalendarRepository.futureDayTitle(row.date, currentToday))
            }

            is Row.Event -> RemoteViews(context.packageName, R.layout.widget_event_row).apply {
                val event = row.event
                val now = System.currentTimeMillis()
                val isToday = row.date == currentToday
                val isOngoing = !event.allDay && isToday && event.end > event.start && now >= event.start && now < event.end
                val isPast = !event.allDay && isToday && event.end <= now

                val titleColor = ContextCompat.getColor(
                    context,
                    if (isPast) R.color.widget_past_text else R.color.widget_text
                )
                val startColor = ContextCompat.getColor(
                    context,
                    when {
                        event.allDay || isOngoing -> R.color.widget_accent
                        isPast -> R.color.widget_past_text
                        else -> R.color.widget_time
                    }
                )
                val endColor = ContextCompat.getColor(
                    context,
                    if (isPast) R.color.widget_past_text else R.color.widget_muted
                )

                setInt(
                    R.id.event_row,
                    "setBackgroundResource",
                    if (isOngoing) R.drawable.widget_event_ongoing_bg else R.drawable.widget_event_row_bg
                )
                setTextViewText(R.id.event_time_start, CalendarRepository.startText(event))
                setTextColor(R.id.event_time_start, startColor)
                setInt(
                    R.id.event_time_start,
                    "setBackgroundResource",
                    if (event.allDay) R.drawable.widget_allday_badge_bg else 0
                )
                val padH = if (event.allDay) dp(6) else 0
                val padV = if (event.allDay) dp(2) else 0
                setViewPadding(R.id.event_time_start, padH, padV, padH, padV)

                val end = CalendarRepository.endText(event)
                if (end.isBlank()) {
                    setViewVisibility(R.id.event_time_end, View.GONE)
                } else {
                    setViewVisibility(R.id.event_time_end, View.VISIBLE)
                    setTextViewText(R.id.event_time_end, end)
                    setTextColor(R.id.event_time_end, endColor)
                }
                setTextViewText(R.id.event_title, event.title)
                setTextColor(R.id.event_title, titleColor)
                setInt(R.id.event_color, "setColorFilter", event.color)
                val clickMillis = if (event.allDay) {
                    row.date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                } else {
                    event.start
                }
                setOnClickFillInIntent(
                    R.id.event_row,
                    Intent().setData(CalendarLauncher.dayUri(clickMillis))
                )
            }

            Row.EmptyToday -> RemoteViews(context.packageName, R.layout.widget_empty_state)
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

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        /** 缓存有效期：覆盖“广播刷新 → 桌面绑定”这几十毫秒。 */
        const val FRESH_MS = 3_000L
        const val HEADER_BIT = 1L shl 62
        const val EVENT_BIT = 1L shl 63
        const val FNV_OFFSET = -0x340d631b7bdddcdbL
        const val FNV_PRIME = 0x100000001b3L
    }
}
