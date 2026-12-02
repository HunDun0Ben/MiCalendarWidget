# ISSUE-05 低：广播 `PendingResult` 要等整个队列排空才 finish

> Issue ID: `ISSUE-05`

## 状态

待修复（本 issue 创建时未修复）。属于设计风险，当前用例未观测到超时。

## 位置

- `app/src/main/java/com/example/micalendarwidget/WidgetRefresher.kt:38-39`（`finishers` 列表）
- `app/src/main/java/com/example/micalendarwidget/WidgetRefresher.kt:59-84`（`drain` 循环）
- `app/src/main/java/com/example/micalendarwidget/WidgetRefresher.kt:86-98`（`finishAllLocked`）

```kotlin
while (true) {
    val fullRoot = synchronized(lock) {
        if (!pending) {
            finishAllLocked()
            return
        }
        pending = false
        ...
    }
    refresh(context, fullRoot)
    Thread.sleep(SETTLE_MS)
}
```

## 现象

正常情况下感知不到：一批广播几十毫秒内就结束，`finish()` 及时调用。

风险场景是大批量日历写入（初次同步几百条日程、批量删除/导入）时：

- `PROVIDER_CHANGED` 持续到来，`pending` 一直被重新置位；
- `drain` 只要在检查点看到 `pending == true` 就不会调用 `finishAllLocked()`；
- 第一条广播的 `PendingResult` 会被一直持有，直到整个突发结束。

如果突发持续超过 10 秒，会出现系统日志/告警（`Broadcast receiver ... did not finish in 10s`），对应广播被判定为超时，进程在前台优先级上被多占用一段时间。

## 触发条件

- 进程存活、已注册 `PROVIDER_CHANGED` 接收器；
- 日历数据以高频率连续变化（每次变化都发广播），且总时长接近或超过 10 秒。

单条新增/修改、正常人工操作不会触发。

## 根因

`PendingResult.finish()` 与「队列是否排空」绑定，而不是与「这一批广播是否已经被处理」绑定。`finishers` 是全局累积的，只有 `pending == false` 时统一释放。

## 期望

每条广播的 `PendingResult` 在它带来的一次（或合并后的一次）刷新完成后就结束，不随队列长度无限延后。

## 修复建议

让 `finishers` 按批释放：

```kotlin
while (true) {
    val (fullRoot, batch) = synchronized(lock) {
        if (!pending) return
        pending = false
        val full = pendingFullRoot
        pendingFullRoot = false
        val results = finishers.toList()
        finishers.clear()
        full to results
    }
    try {
        refresh(context, fullRoot)
    } catch (t: Throwable) {
        Log.e(TAG, "refresh failed", t)
    } finally {
        batch.forEach { runCatching { it.finish() } }
    }
    Thread.sleep(SETTLE_MS)
}
```

`completions`（`CalendarJobService` 的 `jobFinished`）建议同样按批处理，或在循环外用一个硬性截止时间（例如 5 秒）兜底释放，避免 Job 长时间不结束。

注意：`request()` 里 `workerRunning` 的复用逻辑不受影响；批次之间仍然共享同一个 `SETTLE_MS` 合并窗口。

## 验证

1. 造数：向设备日历批量写入 300+ 条日程（脚本或 ICS 导入，标题统一 `__test_` 前缀，验证后清理）。
2. 观察 `adb logcat -b events | grep am_broadcast` 或 `adb shell dumpsys activity broadcasts`，确认没有 `did not finish` 类告警。
3. 确认刷新行为未回退：单条修改仍是 `changed=true` 且 1-5 秒内更新（TC-R1）；窗口外修改仍是 `changed=false`（TC-R2）。
4. 确认 `CalendarJobService` 仍能在刷新后正常 `jobFinished` 并重新注册（TC-R4）。

## 关联

- `CalendarJobService.kt:18-21`（`onDone` → `jobFinished` + 重新注册）
- 用例：TC-R1、TC-R2、TC-R4
