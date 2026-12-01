package com.example.micalendarwidget

import android.os.SystemClock

/**
 * 进程内的日程快照缓存。
 *
 * 广播到达时（用户还在日历里）就把数据查好放进来，等桌面真正绑定
 * [CalendarWidgetService] 时直接命中，不再现场查 Instances。
 *
 * 只放内存，不落盘：进程被系统回收时最坏情况就是回到“绑定时再查”，
 * 不会出现写了一半的缓存文件。
 */
object AgendaCache {
    @Volatile
    private var snapshot: AgendaSnapshot? = null

    @Volatile
    private var savedAt = 0L

    fun get(): AgendaSnapshot? = snapshot

    fun put(value: AgendaSnapshot) {
        snapshot = value
        savedAt = SystemClock.elapsedRealtime()
    }

    fun clear() {
        snapshot = null
        savedAt = 0L
    }

    /** 缓存写入距今多久；缓存为空时返回 [Long.MAX_VALUE]。 */
    fun ageMs(): Long {
        val current = snapshot ?: return Long.MAX_VALUE
        if (savedAt == 0L) return Long.MAX_VALUE
        val age = SystemClock.elapsedRealtime() - savedAt
        return if (age < 0) Long.MAX_VALUE else age
    }
}
