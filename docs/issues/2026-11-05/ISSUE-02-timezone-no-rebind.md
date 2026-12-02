# ISSUE-02 中：时区变更后列表不重绑，事件时间仍显示旧时区

> Issue ID: `ISSUE-02`

## 状态

待修复（本 issue 创建时未修复）。

## 位置

- `app/src/main/java/com/example/micalendarwidget/WidgetRefresher.kt:113`
- `app/src/main/java/com/example/micalendarwidget/WidgetRefresher.kt:123-129`
- 相关：`CalendarRepository.kt` 中 `CalendarEvent.signature`（`:24-27`）与 `AgendaSnapshot.signature`（`:37-46`）

```kotlin
val snapshot = CalendarRepository.refreshSnapshot(context, previous, force = fullRoot)
val changed = snapshot != previous
...
if (changed) {
    ids.forEach { manager.notifyAppWidgetViewDataChanged(it, R.id.widget_list) }
}
```

## 现象

切换系统时区（或时间同步导致时区变化）后：

- 小部件头部日期会更新（`updateContainer` 无条件执行）；
- 但每行左侧的 `HH:mm` 仍是按 **旧时区** 渲染的值；
- 直到下一次真正的日程数据变更（增删改）才会恢复正确。

日志证据：时区切换时只有

```
I/CalendarWidget: refresh src=container changed=false days=3 end=... wide=false
```

`changed=false` 表示没有触发列表重绑。

## 触发条件

需要同时满足：

1. 系统触发了 `TIMEZONE_CHANGED`（`CalendarWidgetProvider.kt:24-30` 会以 `fullRoot = true` 进入刷新）；
2. 切换前后，事件集合和事件归日（`LocalDate`）都没有变化 —— 对绝大多数不在午夜附近的日程成立；
3. 旧时区与新时区存在偏移差（例如 Asia/Shanghai → Europe/London）。

欧洲/北美夏令时切换、出差改时区都属于这个场景。中国区无夏令时，所以本地日常使用不会遇到。

## 根因

`changed` 只比较 `AgendaSnapshot` 的相等性，而快照里保存的是 `CalendarEvent.start/end` 的 **毫秒时间戳** 和日期分组，不包含任何「按当前时区渲染出来的字符串」：

- `CalendarEvent.signature = "$id|$title|$start|$end|$color|$allDay"`，没有时区；
- 时间文本是 `startText()` / `endText()` 在 **绑定行时** 用 `ZoneId.systemDefault()` 现场格式化的（`CalendarRepository.kt:64-70`）。

时区变了，毫秒值没变，所以 `changed = false`，不会调用 `notifyAppWidgetViewDataChanged`。

而 `updateContainer()` 里重建的 adapter Intent 每次都是等价的：

- `data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))`，内容只由组件 + widget id 决定；
- `AbsListView.setRemoteViewsAdapter()` 用 `Intent.filterEquals` 比较（**不比较 extras**），相等就直接 `return`，不会重新连接 `CalendarWidgetService`，也就不会走 `onDataSetChanged()`。

所以「容器刷新」并不能顺带把行重新绑定，时间文本保持旧值。

## 期望

`TIMEZONE_CHANGED` 之后，行内时间应按新时区显示（与头部日期、归日一起更新）。
现有用例 `docs/TEST-CASES.md` TC-R6 只写了「头部日期与事件归日正确」，本 issue 建议把「行内时间」补进期望。

## 修复建议

优先方案：把时区纳入 **指纹（`signature`）**，让「渲染结果可能不同」本身成为一个变更信号。

注意：只给 `AgendaSnapshot` 加一个 `zoneId` 字段是不够的——`refreshSnapshot` 在 `force = false` 时会先比较指纹并直接 `return previous`，返回值仍是旧快照，`changed` 依然为 false。必须让指纹本身带上时区：

```kotlin
private fun signatureOf(
    raw: List<Pair<LocalDate, CalendarEvent>>,
    windowEnd: LocalDate
): Set<String> = buildSet {
    raw.asSequence()
        .filter { it.first <= windowEnd }
        .mapTo(this) { it.second.signature }
    // 渲染结果依赖当前时区，切换时区必须视为内容变化
    add("zone=" + ZoneId.systemDefault().id)
}
```

这样两条路径都能生效：

- `refreshSnapshot(force = false)` 的增量早退（`signatureOf(raw, windowEnd) == previous.signature`）在时区变更后为 false，不会返回旧快照；
- `changed = snapshot != previous`（data class 比较包含 `signature`）为 true，正常触发 `notifyAppWidgetViewDataChanged`。

如果不想改指纹的语义，也可以在 `refreshSnapshot` 里显式比较 `previous` 的时区与当前时区，不一致时按 `force` 处理；效果等价，但要多存一个字段。

备选方案：`fullRoot == true` 时无条件 `notifyAppWidgetViewDataChanged`。实现最简单，但 30 分钟周期刷新（`APPWIDGET_UPDATE` 也是 `fullRoot = true`）会导致每 30 分钟重绑一次列表，滚动位置可能被 Reset，和「内容没变不重绘」的设计相悖，不推荐。

## 验证

1. 设备设置 → 系统 → 日期和时间 → 关闭「自动设置时区」，手动切到与当前相差 ≥ 1 小时的时区。
2. `adb logcat -s CalendarWidget`，期望出现 `changed=true`（或 `src=container` 后紧跟一次列表重绑对应的 `onDataSetChanged`）。
3. 观察事件时间列，应与日历 App 内的显示一致。
4. 切回原时区，重复确认。
5. 顺带回归 TC-R2：窗口外修改仍应是 `changed=false`，不能因为这次改动变成每次都重绘。

## 关联

- 触发入口：`CalendarWidgetProvider.kt:24-30`（`ACTION_TIME_CHANGED` / `ACTION_TIMEZONE_CHANGED` / `ACTION_DATE_CHANGED`）
- 文本格式化：`CalendarRepository.kt:64-70`
- 用例：TC-R6（建议扩充）
