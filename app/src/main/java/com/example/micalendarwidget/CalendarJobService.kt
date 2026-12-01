package com.example.micalendarwidget

import android.app.job.JobParameters
import android.app.job.JobService

/**
 * 日历内容变化时由 JobScheduler 拉起。
 *
 * 为什么需要它：MIUI 的 Greezer 会直接丢弃发给“已缓存进程”的
 * PROVIDER_CHANGED 广播（日志：Greezer Denial），系统组件之所以能实时更新，
 * 是因为它是系统应用。JobScheduler 由 system_server 调度，是第三方应用
 * 不依赖常驻进程也能被唤醒的官方途径。
 *
 * 内容触发的任务执行完会被系统移除，所以每次结束都要重新注册。
 */
class CalendarJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (!WidgetJob.hasWidgets(applicationContext)) {
            WidgetJob.cancel(applicationContext)
            jobFinished(params, false)
            return false
        }
        WidgetRefresher.request(applicationContext, fullRoot = false) {
            jobFinished(params, false)
            WidgetJob.scheduleIfNeeded(applicationContext)
        }
        // 保持任务存活到刷新结束，避免进程刚被拉起又被冻结
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        WidgetJob.scheduleIfNeeded(applicationContext)
        return true
    }
}
