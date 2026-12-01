package com.example.micalendarwidget

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

data class CalendarEvent(
    val id: Long,
    val title: String,
    val start: Long,
    val end: Long,
    val color: Int,
    val allDay: Boolean
) {
    /** 判断“显示内容是否变化”用的指纹，不看数据库的 dirty 状态。 */
    val signature: String
        get() = "$id|$title|$start|$end|$color|$allDay"
}

enum class EventTemporalState {
    UPCOMING,
    ONGOING,
    PAST
}

data class DayGroup(val date: LocalDate, val events: List<CalendarEvent>)

/**
 * 小部件当前应该显示的内容。
 *
 * [signature] 只覆盖 [today, windowEnd] 这一段，用来快速判断一次日历变更
 * 是否落在“已经显示出来的日期”里；[zoneId] 与 [temporalSignature] 用来感知
 * 时区切换以及今天定时日程“未开始 → 进行中 → 已结束”的状态变化。
 */
data class AgendaSnapshot(
    val today: LocalDate,
    /** 最后一个被显示的日期。 */
    val windowEnd: LocalDate,
    /** 今天 + 之后最近两个有日程的天。 */
    val days: List<DayGroup>,
    val signature: Set<String>,
    /** 30 天内不足两个“有日程的未来天”，任何变更都可能改变窗口，只能全量重算。 */
    val needsWideScan: Boolean,
    val zoneId: String = ZoneId.systemDefault().id,
    val temporalSignature: List<String> = emptyList()
)

object CalendarRepository {
    private const val SCAN_DAYS = 30L
    private const val FUTURE_DAYS = 2
    private const val MAX_EVENTS = 200
    private const val DEFAULT_COLOR = 0xFF2F6BFF.toInt()

    private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
    private val dateFormat = DateTimeFormatter.ofPattern("M月d日")

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun headerDateText(date: LocalDate): String =
        date.format(dateFormat)

    fun headerWeekdayText(date: LocalDate): String =
        date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.CHINA)

    fun futureDayTitle(date: LocalDate): String =
        headerDateText(date) + headerWeekdayText(date)

    fun temporalState(
        event: CalendarEvent,
        eventDate: LocalDate,
        today: LocalDate,
        nowMillis: Long = System.currentTimeMillis()
    ): EventTemporalState {
        if (event.allDay || eventDate != today) return EventTemporalState.UPCOMING
        if (event.end > event.start && nowMillis >= event.start && nowMillis < event.end) {
            return EventTemporalState.ONGOING
        }
        if (event.end <= nowMillis) return EventTemporalState.PAST
        return EventTemporalState.UPCOMING
    }

    fun startText(event: CalendarEvent): String =
        if (event.allDay) "全天"
        else clockFormat.withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(event.start))

    fun endText(event: CalendarEvent): String =
        if (event.allDay || event.end <= event.start) ""
        else clockFormat.withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(event.end))

    /** 全量重建：今天 + 之后最近两个有日程的天，向后最多扫 30 天。 */
    fun buildSnapshot(
        context: Context,
        today: LocalDate = LocalDate.now(ZoneId.systemDefault())
    ): AgendaSnapshot {
        val zoneId = ZoneId.systemDefault().id
        val nowMillis = System.currentTimeMillis()
        if (!hasPermission(context)) return emptySnapshot(today, zoneId)
        val raw = queryInstances(context, today, today.plusDays(SCAN_DAYS))
        return assemble(today, raw, zoneId, nowMillis)
    }

    /**
     * 增量刷新。
     *
     * 1. 只查 [today, windowEnd] 这一段（通常就是今天 + 接下来几天）；
     * 2. 数据指纹与今日时间状态都未变 → 返回上一份快照，调用方可以完全不刷新；
     * 3. 数据指纹不变但今日日程跨越了开始/结束时间 → 更新 [AgendaSnapshot.temporalSignature]；
     * 4. 指纹变了 → 用这一段重建；如果未来天不足两个（例如显示中最后一天的
     *    唯一一条日程被删除），再从 [windowEnd] 之后继续向后补扫。
     */
    fun refreshSnapshot(
        context: Context,
        previous: AgendaSnapshot?,
        force: Boolean = false
    ): AgendaSnapshot {
        val zone = ZoneId.systemDefault()
        val zoneId = zone.id
        val today = LocalDate.now(zone)
        val nowMillis = System.currentTimeMillis()
        if (!hasPermission(context)) return emptySnapshot(today, zoneId)
        if (
            force ||
            previous == null ||
            previous.today != today ||
            previous.zoneId != zoneId ||
            previous.needsWideScan
        ) {
            return buildSnapshot(context, today)
        }

        val windowEnd = maxOf(previous.windowEnd, today)
        val raw = queryInstances(context, today, windowEnd)
        if (signatureOf(raw, windowEnd) == previous.signature) {
            val currentTemporal = temporalSignatureOf(previous.days, today, nowMillis)
            return if (currentTemporal == previous.temporalSignature) {
                previous
            } else {
                previous.copy(temporalSignature = currentTemporal)
            }
        }

        val candidate = assemble(today, raw, zoneId, nowMillis)
        if (candidate.days.size - 1 >= FUTURE_DAYS) return candidate

        // 显示窗口内的天数被删空了，从原来的 windowEnd 之后继续找下一个有日程的天。
        val tail = queryInstances(context, windowEnd.plusDays(1), today.plusDays(SCAN_DAYS))
        return assemble(today, raw + tail, zoneId, nowMillis)
    }

    private fun assemble(
        today: LocalDate,
        raw: List<Pair<LocalDate, CalendarEvent>>,
        zoneId: String,
        nowMillis: Long
    ): AgendaSnapshot {
        val grouped = raw
            .sortedWith(
                compareBy<Pair<LocalDate, CalendarEvent>> { it.first }
                    .thenByDescending { it.second.allDay }
                    .thenBy { it.second.start }
            )
            .groupBy({ it.first }, { it.second })

        val days = mutableListOf<DayGroup>()
        days += DayGroup(today, grouped[today].orEmpty())

        var futureDays = 0
        for ((date, events) in grouped) {
            if (date <= today) continue
            days += DayGroup(date, events)
            futureDays++
            if (futureDays >= FUTURE_DAYS) break
        }

        val windowEnd = days.last().date
        return AgendaSnapshot(
            today = today,
            windowEnd = windowEnd,
            days = days,
            signature = signatureOf(raw, windowEnd),
            needsWideScan = futureDays < FUTURE_DAYS,
            zoneId = zoneId,
            temporalSignature = temporalSignatureOf(days, today, nowMillis)
        )
    }

    private fun temporalSignatureOf(
        days: List<DayGroup>,
        today: LocalDate,
        nowMillis: Long
    ): List<String> {
        val todayEvents = days.firstOrNull()?.takeIf { it.date == today }?.events.orEmpty()
        return todayEvents.mapNotNull { event ->
            if (event.allDay) {
                null
            } else {
                val state = temporalState(event, today, today, nowMillis)
                "${event.id}|${event.start}|${event.end}|${state.ordinal}"
            }
        }
    }

    private fun signatureOf(
        raw: List<Pair<LocalDate, CalendarEvent>>,
        windowEnd: LocalDate
    ): Set<String> = raw.asSequence()
        .filter { it.first <= windowEnd }
        .map { it.second.signature }
        .toSet()

    private fun emptySnapshot(today: LocalDate, zoneId: String) = AgendaSnapshot(
        today = today,
        windowEnd = today,
        days = listOf(DayGroup(today, emptyList())),
        signature = emptySet(),
        needsWideScan = false,
        zoneId = zoneId,
        temporalSignature = emptyList()
    )

    /** 查询 [from, toInclusive] 内的实例，并按本地日期归属。 */
    private fun queryInstances(
        context: Context,
        from: LocalDate,
        toInclusive: LocalDate
    ): List<Pair<LocalDate, CalendarEvent>> {
        if (toInclusive < from) return emptyList()

        val zone = ZoneId.systemDefault()
        val localStart = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val localEnd = toInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val utcStart = from.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val utcEnd = toInclusive.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val startMillis = minOf(localStart, utcStart)
        val endMillis = maxOf(localEnd, utcEnd)
        if (endMillis <= startMillis) return emptyList()

        val visibleCalendars = visibleCalendarIds(context)
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_COLOR,
            CalendarContract.Instances.CALENDAR_COLOR,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.STATUS
        )
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, startMillis)
            ContentUris.appendId(it, endMillis)
        }.build()

        val collected = ArrayList<Pair<LocalDate, CalendarEvent>>()
        context.contentResolver.query(
            uri,
            projection,
            null,
            null,
            CalendarContract.Instances.BEGIN + " ASC"
        )?.use { cursor ->
            val iEventId = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
            val iTitle = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
            val iBegin = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
            val iEnd = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
            val iAllDay = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
            val iEventColor = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_COLOR)
            val iCalendarColor = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_COLOR)
            val iCalendarId = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_ID)
            val iStatus = cursor.getColumnIndexOrThrow(CalendarContract.Instances.STATUS)

            while (cursor.moveToNext() && collected.size < MAX_EVENTS) {
                val calendarId = cursor.getLong(iCalendarId)
                if (visibleCalendars.isNotEmpty() && calendarId !in visibleCalendars) continue

                val status = if (cursor.isNull(iStatus)) 0 else cursor.getInt(iStatus)
                if (status == CalendarContract.Events.STATUS_CANCELED) continue

                val begin = cursor.getLong(iBegin)
                var end = cursor.getLong(iEnd)
                if (end <= begin) end = begin

                val allDay = !cursor.isNull(iAllDay) && cursor.getInt(iAllDay) == 1
                // 全天事件在 CalendarContract 中以 UTC 00:00 存储；定时事件按本地时区归日并过滤边界外记录
                var date = if (allDay) {
                    val d = Instant.ofEpochMilli(begin).atZone(ZoneOffset.UTC).toLocalDate()
                    if (d < from && end > utcStart) from else d
                } else {
                    if (end <= localStart || begin >= localEnd) continue
                    val d = Instant.ofEpochMilli(begin).atZone(zone).toLocalDate()
                    if (d < from) from else d
                }
                if (date < from || date > toInclusive) continue

                val title = cursor.getString(iTitle).orEmpty().ifBlank { "无标题日程" }
                val eventColor = if (cursor.isNull(iEventColor)) 0 else cursor.getInt(iEventColor)
                val calendarColor = if (cursor.isNull(iCalendarColor)) 0 else cursor.getInt(iCalendarColor)
                val color = when {
                    eventColor != 0 -> eventColor
                    calendarColor != 0 -> calendarColor
                    else -> DEFAULT_COLOR
                }
                collected += date to CalendarEvent(
                    id = cursor.getLong(iEventId),
                    title = title,
                    start = begin,
                    end = end,
                    color = color,
                    allDay = allDay
                )
            }
        }
        return collected
    }

    private fun visibleCalendarIds(context: Context): Set<Long> = try {
        val ids = mutableSetOf<Long>()
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID),
            CalendarContract.Calendars.VISIBLE + "=1",
            null,
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) ids += cursor.getLong(0)
        }
        ids
    } catch (t: Throwable) {
        emptySet()
    }
}
