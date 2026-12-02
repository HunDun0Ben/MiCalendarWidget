# ISSUE-04 低：尾部补扫把跨窗口的长时事件重复算到两天

> Issue ID: `ISSUE-04`

## 状态

待修复（本 issue 创建时未修复）。

## 位置

- `app/src/main/java/com/example/micalendarwidget/CalendarRepository.kt:105-110`（`refreshSnapshot` 的补扫分支）
- `app/src/main/java/com/example/micalendarwidget/CalendarRepository.kt:221-225`（`queryInstances` 把「开始早于 from」的定时事件改归到 `from`）

```kotlin
val raw = queryInstances(context, today, windowEnd)
...
val tail = queryInstances(context, windowEnd.plusDays(1), today.plusDays(SCAN_DAYS))
return assemble(today, raw + tail)
```

```kotlin
var date = Instant.ofEpochMilli(begin).atZone(zone).toLocalDate()
if (!allDay && date < from) date = from
```

## 现象

一个 **持续多天的定时事件**（非全天）会在小部件里出现两行，分属两个不同的日期分组；`days` 会比实际多一天。

## 触发条件

四个条件同时成立才会走到这条路径：

1. 存在一条定时事件（`allDay == false`），开始时间在 `[today, windowEnd]` 内，结束时间晚于 `windowEnd`（例如「今天 09:00 → 5 天后 18:00」的出差、长会、假期）；
2. 上一次快照 `needsWideScan == false`（即窗口里有今天 + 2 个未来天），走的是增量路径；
3. 窗口内发生变更，且变更后窗口里只剩 1 个未来的「有日程天」；
4. 最常见的方式：删除最后一个显示天的唯一一条日程（即 TC-R3 的场景）。

第 3 步后 `candidate.days.size - 1 < 2`，进入补扫：`queryInstances(windowEnd+1, ...)` 里，这条长时事件的 `begin` 早于 `from`，被改归到 `windowEnd+1`，于是它同时出现在：

- `raw` 中，归到今天（`:224` 的 clamp 生效）；
- `tail` 中，归到 `windowEnd+1`。

`assemble(today, raw + tail)` 不做去重，两行都会进 `days`。全天事件不受影响（`allDay` 走 `date < from` 直接 `continue`），所以只有「跨天定时事件」会中招。

## 期望

同一实例（同一 `EVENT_ID` + 同一 `start`）只出现一次，归在开始那天（与 TC-D6 的语义一致：跨夜事件归到今天，不重复出现在其它天）。

## 修复建议

方案 A（最小改动）：合并后按实例去重，保留先出现（即 `raw` 里较早日期）的那条：

```kotlin
val merged = (raw + tail).distinctBy { it.second.id to it.second.start }
return assemble(today, merged)
```

方案 B（更准确）：给 `queryInstances` 增加参数，补扫时不要 clamp 开始早于 `from` 的事件——这类事件已经归属到更早的日期，补扫阶段不应再算作「窗口后第一个有日程的天」：

```kotlin
private fun queryInstances(
    context: Context,
    from: LocalDate,
    toInclusive: LocalDate,
    includeOngoing: Boolean = true
)
...
val beginsBefore = date < from
if (beginsBefore && !includeOngoing) continue
if (!allDay && beginsBefore) date = from
```

## 验证

1. 造一条定时事件：今天 09:00 → 5 天后 18:00（标题用 `__test_` 前缀，验证完删除，参考 AGENTS.md）。
2. 保证窗口 = 今天 + 2 个未来天，并让最后一个显示天只有 1 条日程。
3. 删除该唯一日程，触发补扫。
4. `logcat -s CalendarWidget` 观察 `days=` 与 `end=`；界面上该长时事件只应出现一次（今天分组）。
5. 回归 TC-D6（跨夜定时事件只归今天的一次）与 TC-R3（窗口补齐行为不变）。

## 关联

- 用例：TC-R3、TC-D6
- 相关设计说明：`README.md`「数据窗口规则」
