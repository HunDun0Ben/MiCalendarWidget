# ISSUE-03 中低：缺少 `onDisabled`，删除最后一个部件后 Job 持续唤醒进程

> Issue ID: `ISSUE-03`

## 状态

待修复（本 issue 创建时未修复）。

## 位置

- `app/src/main/java/com/example/micalendarwidget/CalendarWidgetProvider.kt:19-22`（只有 `onEnabled`，没有 `onDisabled`）
- `app/src/main/java/com/example/micalendarwidget/WidgetJob.kt:18-20`（`JOB_ID` 为 `private const`，外部取不到）
- `app/src/main/java/com/example/micalendarwidget/CalendarJobService.kt:18-21`（每次执行完无条件重新注册）
- `app/src/main/java/com/example/micalendarwidget/MainActivity.kt:19`、`BootReceiver.kt:15`（不判断是否还有部件）

## 现象

用户把桌面上的「日程小部件」删掉后，本应用仍然会在每次日历写库时被拉起一次：

- `logcat -s CalendarWidget` 会持续出现 `refresh src=data changed=...`，即使 `getAppWidgetIds()` 已为空；
- 进程无用启动，属于单纯的耗电 / 后台活跃，不会产生错误结果。

## 触发条件

1. 添加过小部件（`onEnabled` / `onUpdate` 已注册内容触发 Job）；
2. 从桌面移除最后一个部件（此时没有任何代码取消 Job）；
3. 之后在任意日历 App 里增删改日程。

内容触发 Job 是一次性的（`CalendarJobService` 自己重新注册），因此没有「最后一个部件被移除」这个终止条件。

## 根因

`WidgetJob.schedule()` 目前只负责注册，没有对应的 `cancel()` 出口：

```kotlin
override fun onEnabled(context: Context) {
    super.onEnabled(context)
    WidgetJob.schedule(context)
}
// 缺失：onDisabled -> JobScheduler.cancel(JOB_ID)
```

`AppWidgetProvider.onDisabled()` 是系统在「最后一个部件被移除」时回调的唯一时机。错过它之后，`CalendarJobService.onStartJob()` 的完成回调（`CalendarJobService.kt:18-21`）会继续无条件 `WidgetJob.schedule()`，形成自我续期。

`MainActivity`（每次启动）和 `BootReceiver`（每次开机 / 覆盖安装）也会注册 Job，同样不检查是否存在部件。

## 期望

删除最后一个部件后，不应再有 Job 触发；重新添加部件时 `onEnabled`/`onUpdate` 会重新注册。

## 修复建议

1. `WidgetJob` 暴露 id + 取消能力：

```kotlin
object WidgetJob {
    internal const val JOB_ID = 0x0CA1

    fun cancel(context: Context) {
        context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
    }
}
```

2. Provider 增加回调：

```kotlin
override fun onDisabled(context: Context) {
    super.onDisabled(context)
    WidgetJob.cancel(context)
}
```

3. `schedule()` 里加一道保险，没有部件就不注册（顺带覆盖 `MainActivity` / `BootReceiver` 直接调用的情况）：

```kotlin
fun schedule(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    val ids = manager.getAppWidgetIds(ComponentName(context, CalendarWidgetProvider::class.java))
    if (ids.isEmpty()) {
        cancel(context)
        return
    }
    ...
}
```

4. `CalendarJobService.onStartJob` 完成回调保持调用 `schedule()` 即可，由第 3 步统一兜底。

## 验证

1. 添加部件 → `adb shell dumpsys jobscheduler | grep -A22 "JOB #.*CalendarJobService"`，确认任务存在。
2. 移除桌面上的最后一个部件。
3. 再次执行上面的 `dumpsys`，应查不到该 Job（或状态为 cancelled）。
4. 在日历里随意新增一条日程，`logcat -s CalendarWidget` 不应出现新的 `refresh src=...`。
5. 重新添加部件，重复第 1 步，确认任务恢复注册。

## 关联

- `README.md`「刷新机制 / 三条触发源」
- 用例：TC-R4（Job 兜底）、TC-S 系列（覆盖安装/开机）
