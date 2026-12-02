# 问题记录

本次开发中实际踩到的坑，按「现象 → 日志 → 根因 → 解法 → 预防」记录。

目录：

1. 卸载重装后「载入窗口小部件时出现问题」
2. `PROVIDER_CHANGED` 过滤器缺少 `<data>`，广播匹配不上
3. MIUI Greezer 丢弃发给缓存进程的日历广播
4. Doze 白名单对 Greezer 无效
5. 内容触发 Job 不能 `setPersisted(true)`
6. 内容触发 Job 执行一次后被系统移除
7. 集合小部件没有「只更新某一行」的 API
8. `RemoteViewsFactory` 没有 `getItemViewType()`
9. 包可见性缺失，「打开日历」变成打开自己的 App
10. `adb shell am broadcast` 不能用来验证 manifest 过滤器
11. `APPWIDGET_UPDATE` 是受保护广播，shell 发不出去
12. 屏幕熄灭时 JobScheduler 被推迟
13. 全量刷新太慢：双份重建 + 30 天查询
14. 全天事件跨时区归日错位与点击偏移
15. 移除全部小部件后 JobScheduler 仍残留唤醒
16. 列表文字硬编码 ARGB 导致深浅色切换后颜色冻住
17. 日历数据未变时，今日日程「进行中 / 已结束」状态不更新
18. 自定义签名配置无法自动生成 Keystore 与跨机覆盖安装签名冲突
19. `MainActivity` 权限回调重复重建视图与 `WindowInsets` 漏派发

---

## 1. 卸载重装后「载入窗口小部件时出现问题」

### 现象

- 桌面上的小部件显示「载入窗口小部件时出现问题」
- 应用本身能启动，日志也正常

### 日志特征

```
W/ResourcesManager(30956): failed to preload asset path
  '/data/app/~~P_YEo2C0-cHPqB-92kh7Uw==/com.example.micalendarwidget-jS6-.../base.apk'
W/AppWidgetHostView: Error inflating RemoteViews
android.content.res.Resources$NotFoundException:
  Resource ID #0x7f0b0029 type #0x10 is not valid
```

`0x7f0b0029` 就是 `layout/widget_calendar`。

### 根因

卸载重装后 APK 安装路径变了（`~~P_YEo2C0...` → `~~mVKL20o...`），但 MIUI 桌面的
`LauncherAppWidgetHostView` 缓存了旧 APK 的 `Context` / `Resources`，仍按旧路径加载布局。
旧文件已被删除 → 资源加载失败。

这是桌面的缓存缺陷，不是应用代码问题。

### 解法

1. 首选：重启桌面

   ```bash
   adb shell am force-stop com.miui.home
   adb shell input keyevent KEYCODE_HOME
   ```

2. 或者：长按小部件 → 删除 → 重新添加
3. 或者：重启手机
4. **不需要重装 APK**

### 预防

- 一律用 `adb install -r` 覆盖安装
- 如果真的要先卸载，**先删掉桌面上的小部件**，装完再加回来
- 判断依据：`dumpsys package` 里 `firstInstallTime` 被重置 = 发生了全新安装

---

## 2. `PROVIDER_CHANGED` 过滤器缺少 `<data>`，广播匹配不上

### 现象

系统日历组件修改日程后立刻更新，我们的小部件不更新（只能等 30 分钟周期或手动刷新）。

### 日志特征

`dumpsys activity broadcasts` 里这条广播的接收者有 10 个，全是系统组件/Google 服务，
**没有我们**。

### 根因

日历 Provider 发出的广播带 data：

```
act=android.intent.action.PROVIDER_CHANGED dat=content://com.android.calendar
```

而清单里只写了 `<action>`，没有 `<data>`。IntentFilter 的规则是：
**广播带 data 时，过滤器必须声明匹配的 data，否则不匹配。**

### 解法

必须把 `PROVIDER_CHANGED` **单独**放在一个带 `<data>` 的 filter 里：

```xml
<intent-filter>
    <action android:name="android.intent.action.PROVIDER_CHANGED"/>
    <data android:scheme="content" android:host="com.android.calendar"/>
</intent-filter>
```

不能和 `TIME_SET` / `DATE_CHANGED` 写在同一个 filter —— `<data>` 作用于整个 filter，
会让这些不带 data 的广播全部匹配失败。

### 预防

- 看到「系统组件能收到、我们收不到」，先查 `dumpsys package <pkg>` 里的 filter 定义
- 用 `dumpsys package com.example.micalendarwidget | grep -A14 "CalendarWidgetProvider filter"` 核对

---

## 3. MIUI Greezer 丢弃发给缓存进程的日历广播

### 现象

- 进程刚跑过（活跃）时，修改日程能秒更新
- 静置一段时间后（进程变成 cached / idle），修改日程完全没反应
- 回到桌面也不一定补上

### 日志特征

```
W/BroadcastQueue(3474): Greezer Denial: sending Intent {
  act=android.intent.action.PROVIDER_CHANGED dat=content://com.android.calendar/... 
  cmp=com.example.micalendarwidget/.CalendarWidgetProvider }
  ... due to receiver ProcessRecord{...} (uid 10392) need cached broadcast
```

### 根因

MIUI 的 Greezer（应用冻结/广播拦截）对处于 cached 状态的第三方应用**直接丢弃** manifest 广播。
系统日历组件是系统应用，不受此限制。

### 解法

增加 **JobScheduler 内容变化触发** 作为第二通道：

```kotlin
JobInfo.Builder(JOB_ID, ComponentName(context, CalendarJobService::class.java))
    .addTriggerContentUri(
        JobInfo.TriggerContentUri(
            CalendarContract.CONTENT_URI,
            JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
        )
    )
    .setTriggerContentUpdateDelay(0L)
    .setTriggerContentMaxDelay(1_000L)
    .build()
```

JobScheduler 由 `system_server` 调度，不经过 Greezer。

### 预防

- 在 MIUI 上，任何「后台依赖广播」的功能都要准备第二条唤醒通道
- 验证时不能只看进程活跃的场景，必须静置 60 秒后再测

---

## 4. Doze 白名单对 Greezer 无效

### 现象

以为加入电池优化白名单就能收到广播，结果仍然被丢弃。

### 实验

```bash
adb shell cmd deviceidle whitelist +com.example.micalendarwidget
```

`dumpsys deviceidle whitelist` 里能看到了，但日志仍然：

```
Greezer Denial: ... need cached broadcast
```

### 根因

Doze 白名单和 MIUI Greezer 是两套机制。前者控制 Doze 期间的网络/任务，
后者控制广播投递和应用冻结。

### 解法

不要依赖 Doze 白名单。用 JobScheduler（见第 3 条），或让用户在
「设置 → 应用 → 日程小部件 → 省电策略」里改成「无限制」（属于用户操作，不可靠）。

### 预防

- 测试结论要写清「加了什么、还是不行」，避免下次重复尝试
- 用完临时白名单后记得移除：

  ```bash
  adb shell cmd deviceidle whitelist -com.example.micalendarwidget
  ```

---

## 5. 内容触发 Job 不能 `setPersisted(true)`

### 现象

`WidgetJob.schedule()` 抛异常，任务注册失败，日志里只有一行 `build job info failed`。

### 日志特征

```
W/CalendarWidget: java.lang.IllegalArgumentException:
  Can't call addTriggerContentUri() on a persisted job
    at android.app.job.JobInfo.enforceValidity(JobInfo.java:2401)
    at android.app.job.JobInfo$Builder.build(JobInfo.java:2303)
    at com.example.micalendarwidget.WidgetJob.schedule(WidgetJob.kt:35) # 历史行号，当前 .build() 位于 WidgetJob.kt:50
```

### 根因

AOSP 明确规定：`addTriggerContentUri()` 与 `setPersisted(true)` 互斥。

### 解法

去掉 `setPersisted(true)`，改用 `BootReceiver` 在开机 / 覆盖安装后重新注册：

```xml
<receiver android:name=".BootReceiver" android:exported="true">
    <intent-filter>
        <action android:name="android.intent.action.BOOT_COMPLETED"/>
        <action android:name="android.intent.action.MY_PACKAGE_REPLACED"/>
    </intent-filter>
</receiver>
```

### 预防

- 组合 JobInfo 参数时先看 `JobInfo.enforceValidity()` 的约束
- 注册失败一定要打印完整异常，不要只打一句「失败」

---

## 6. 内容触发 Job 执行一次后被系统移除

### 现象

第一次修改日程能刷新，第二次就不行了；`dumpsys jobscheduler` 里查不到任务。

### 根因

内容触发的 Job 是**一次性**的：执行完 `jobFinished()` 后会被系统从队列移除。
不会自动保持监听。

### 解法

每次执行完先校验是否仍有活跃小部件，再通过 `WidgetJob.scheduleIfNeeded()` 重新注册（无小部件时自动取消，避免第 15 条的残留唤醒问题）：

```kotlin
override fun onStartJob(params: JobParameters): Boolean {
    if (!WidgetJob.hasWidgets(applicationContext)) {
        WidgetJob.cancel(applicationContext)
        jobFinished(params, false)
        return false
    }
    WidgetRefresher.request(applicationContext, fullRoot = false) {
        jobFinished(params, false)
        WidgetJob.scheduleIfNeeded(applicationContext)   // 关键：按需重新注册
    }
    return true
}
```

`onStopJob` 里也补一次 `WidgetJob.scheduleIfNeeded(applicationContext)`，防止任务被中途取消后永久丢失。

### 预防

- 任何「事件触发型」的 Job 都要考虑「执行后是否还在」
- 验证时至少连续改两次日程，不能只测一次

---

## 7. 集合小部件没有「只更新某一行」的 API

### 现象

期望「只有变化的那一行重绘，其它行不动」，实际做不到。

### 根因

`RemoteViewsService` 暴露的接口只有 `notifyAppWidgetViewDataChanged()`，
桌面收到后会重绑**所有可见子项**。没有按行更新的入口。

### 解法

把目标改成两档：

| 目标 | 是否可行 |
|---|---|
| 内容没变 → 完全不刷新 | ✅ 增量指纹比对 |
| 内容变了 → 只刷列表、不刷容器 | ✅ 数据变更不调用 `updateAppWidget` |
| 只刷某一行 | ❌ 系统不支持 |

另外用 `hasStableIds = true` + 内容哈希 `getItemId()`，避免重绑时滚动位置跳回顶部。

### 预防

设计小部件交互前先确认平台能力边界，别把「行级 diff」写进需求。

---

## 8. `RemoteViewsFactory` 没有 `getItemViewType()`

### 现象

编译失败：

```
e: CalendarWidgetService.kt:86:5 'getItemViewType' overrides nothing.
```

### 根因

`RemoteViewsService.RemoteViewsFactory` 只定义了 `getViewTypeCount()`，
**没有** `getItemViewType()`（那是 `BaseAdapter` 的接口）。

### 解法

删掉 `getItemViewType` 重写；但 `getViewTypeCount()` **不能写死为 `1`**，必须返回 `getViewAt()` 实际会用到的不同布局数量（当前为 `3`：`widget_day_header`、`widget_event_row`、`widget_empty_state`）。`RemoteViewsAdapter` 内部会按 `RemoteViews` 的布局 ID 自动归类复用；若写 `1`，桌面 `ListView` 会在多种行布局之间错误复用并频繁丢弃重建视图。

### 预防

- 不确定接口签名时，直接看 `RemoteViewsService.RemoteViewsFactory` 的源码或文档，不要按 `BaseAdapter` 的经验套
- 每次新增或删减 `getViewAt()` 返回的 layout 文件，都要同步更新 `getViewTypeCount()`

---

## 9. 包可见性缺失，「打开日历」变成打开自己的 App

### 现象

- 点 `＋` 打开的是本应用自己的页面
- 点事件行也是打开本应用

### 日志特征

```
START u0 {act=android.intent.action.VIEW dat=content://com.android.calendar/...
          cmp=com.example.micalendarwidget/.MainActivity
          from uid 10392 ... (realCallingUid=10139)}
```

`realCallingUid=10139` 是桌面，说明确实是小部件发起的，但目标组件错了。

```bash
adb shell dumpsys package com.example.micalendarwidget | grep -A8 "^Queries:"
# Queries:
#   queries via forceQueryable:
#   queries via package name:
#   queries via component:
```

全空。

### 根因

Android 11+ 的包可见性限制：没有声明 `<queries>` 时，
`packageManager.getActivityInfo(ComponentName("com.android.calendar", ...))` 抛
`NameNotFoundException`。

`CalendarLauncher.calendarComponent()` 的候选全部失败 → 回退到 `MainActivity`。

> 之前用 `adb shell am start` 验证「能打开日历」是假阳性：
> shell 拥有全量包可见性，绕过了应用自身的限制。

### 解法

```xml
<queries>
    <package android:name="com.android.calendar" />
    <package android:name="com.xiaomi.calendar" />
    <package android:name="com.miui.calendar" />
    <intent>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.APP_CALENDAR" />
    </intent>
</queries>
```

修好后日志：

```
I/CalendarWidget: calendar component=ComponentInfo{com.android.calendar/
  com.android.calendar.homepage.AllInOneActivity} (explicit)
```

### 预防

- 任何跨应用调用（查组件、查包、查 Activity）先确认可见性
- 验证要用真机点击，不要只用 `adb shell am start`

---

## 10. `adb shell am broadcast` 不能用来验证 manifest 过滤器

### 现象

手动发一条 `PROVIDER_CHANGED`，应用没反应，误判为过滤器配置错误；
或者反过来，手动发成功了，误判为线上也能收到。

### 根因

shell 发出的广播默认不带 `FLAG_RECEIVER_INCLUDE_BACKGROUND`，
系统会跳过 manifest receiver：

```
reason: skipped by policy at enqueue:
  Background execution not allowed
```

而日历 Provider 发出的真实广播带 `flg=0x21000010`（包含该 flag），可以送达。

### 解法

- 验证过滤器：看 `dumpsys activity broadcasts` 里**真实** Provider 广播的接收者列表
- 只想触发一次刷新：用自定义广播（`ACTION_REFRESH` 已从 `AndroidManifest.xml` 的公开 `<intent-filter>` 移除，必须带 `-n` 显式指定组件）

  ```bash
  adb shell am broadcast -a com.example.micalendarwidget.ACTION_REFRESH \
    -n com.example.micalendarwidget/.CalendarWidgetProvider
  ```

### 预防

测试方法要区分「真实事件」和「手动注入」，不要把后者当作前者的证据。

---

## 11. `APPWIDGET_UPDATE` 是受保护广播，shell 发不出去

### 现象

```bash
adb shell am broadcast -a android.appwidget.action.APPWIDGET_UPDATE
```

被系统拒绝或无效，无法用来触发 `onUpdate`。

### 根因

`APPWIDGET_UPDATE` 由 `AppWidgetService` 发送，属于受保护广播，
第三方（包括 shell）不能伪造。

### 解法

用应用自定义的 `ACTION_REFRESH`（须带 `-n` 显式指定组件）触发刷新：

```bash
adb shell am broadcast -a com.example.micalendarwidget.ACTION_REFRESH \
  -n com.example.micalendarwidget/.CalendarWidgetProvider
```

两者在 `CalendarWidgetProvider` 中的区别：

- `APPWIDGET_UPDATE`（`onUpdate()`）：调用 `WidgetRefresher.request(context, fullRoot = true)`（`forceList = false`），仅在数据指纹、`zoneId` 或 `temporalSignature` 变化时才重绑列表；
- `ACTION_REFRESH`：调用 `WidgetRefresher.request(context, fullRoot = true, forceList = true)`，在刷新容器的同时**必定重绑列表**，适合手动刷新与调试验证。

### 预防

调试入口尽量自己定义 action，不要依赖系统受保护广播。

---

## 12. 屏幕熄灭时 JobScheduler 被推迟

### 现象

息屏状态下修改日程，小部件很久不更新；亮屏回到桌面后才是新数据。

### 日志特征

```
JOB #.../3233 ... 
  Satisfied constraints: ... CONTENT_TRIGGER ...
  Unsatisfied constraints:
```

约束都满足了，但任务不执行。

### 根因

息屏 / Doze / MIUI 省电策略会推迟后台任务。这不是 bug，是系统行为。

### 解法

不强行绕过。依赖绑定阶段的兜底：

`CalendarWidgetService.onDataSetChanged()` 会校验缓存日期（`cached.today == today`）、时区（`cached.zoneId == zone.id`）以及新鲜度（3 秒），
任一不满足就现场做一次增量校验，保证回到桌面时数据正确。

### 预防

- 所有「后台可能被推迟」的展示，都要有「前台可见时再校验一次」的兜底
- 验收时把「息屏场景」单独列一条用例（TC-R7）

---

## 13. 全量刷新太慢：双份重建 + 30 天查询

### 现象

修改日程后小部件更新有明显延迟；日志显示每次刷新都重新下发容器并重绑列表。

### 根因

1. `updateAppWidget()` 和 `notifyAppWidgetViewDataChanged()` 各触发一轮完整重建；
2. 每次都查 30 天 `Instances`（展开重复规则，是 Calendar Provider 最重的查询）；
3. 一次编辑常连发 2–3 条 `PROVIDER_CHANGED`，整套流程跑 2–3 遍；
4. 列表数据要等桌面绑定 `RemoteViewsService` 才查询。

### 解法

| 措施 | 效果 |
|---|---|
| 数据变更只 `notifyAppWidgetViewDataChanged`，不动容器 | 省掉一次 RemoteViews inflate |
| 数据指纹 + 时区 + 今日时间状态均未变且非 `forceList` 时不 notify | 窗口外修改 0 次重绘 |
| 只查 `[today, windowEnd]` | 通常几天，而不是 30 天 |
| 单线程队列 + 40ms 合并 | 一次编辑只跑一轮 |
| 广播时预取数据进 `AgendaCache`（绑定时校验日期/时区/3 秒新鲜度） | 桌面绑定时直接命中缓存 |
| `hasStableIds = true` | 重绑不跳滚动位置 |

实测：

```
广播 → updateAppWidget     ~40 ms
进程被冻结 → JobScheduler  1–5 s
窗口外修改                  0 次桌面重绘
```

### 预防

- 小部件刷新要区分「容器」和「数据」两条路径
- 任何「全量重建」都要问一句：能不能只重算变化的那部分

---

## 14. 全天事件跨时区归日错位与点击偏移

### 现象

在东八区（`Asia/Shanghai`）正常，但系统切换到西半球时区（如 UTC-8）后，全天事件会向前错位一天，点击全天事件打开日历也会落到前一天。

### 根因

Android `CalendarContract.Instances` 规范中，全天事件（`ALL_DAY = 1`）的 `BEGIN` / `END` 以 **UTC 00:00** 存储。

- 在 UTC+8 下，UTC 00:00 转本地时间是当天 08:00，恰好掩盖了问题；
- 在 UTC-8 下，UTC 00:00 转本地时间会变成前一天 16:00，按本地时区归日或直接把 `event.start` 传给日历跳转 URI 都会错一天。

### 解法

1. 查询 `Instances` 时取本地区间 `[localStart, localEnd]` 与 UTC 区间 `[utcStart, utcEnd]` 的并集；
2. 全天事件按 `ZoneOffset.UTC` 归属日期（跨多天且 `end > utcStart` 时归到今天），定时事件仍按本地时区归日并过滤边界外记录；
3. 点击全天事件跳转日历时，将归属日期转成本地当天零点时间戳传入 `CalendarLauncher.dayUri()`。

### 预防

处理 `CalendarContract` 时间戳时，必须始终区分 `allDay == true`（UTC 零点）与普通定时事件（本地时区）。

---

## 15. 移除全部小部件后 JobScheduler 仍残留唤醒

### 现象

从桌面删掉全部「日程小部件」后，系统每次修改日历仍会通过 `CalendarJobService` 唤醒应用进程并重新注册下一次监听任务。

### 根因

`CalendarWidgetProvider` 未覆写 `onDisabled()`，且 `CalendarJobService` / `BootReceiver` / `MainActivity` 无条件调用 `WidgetJob.schedule()`。

### 解法

1. 在 `WidgetJob` 新增 `hasWidgets()`、`scheduleIfNeeded()`、`cancel()`；
2. 在 `CalendarWidgetProvider.onDisabled()` 中调用 `WidgetJob.cancel(context)` 和 `AgendaCache.clear()`；
3. `CalendarJobService`、`BootReceiver`、`MainActivity` 统一改调 `WidgetJob.scheduleIfNeeded()`，无活跃小部件时不再注册。

### 预防

任何与桌面小部件绑定的后台监听（JobScheduler / Alarm / Observer），都必须成对实现 `onEnabled()` 注册与 `onDisabled()` 清理。

---

## 16. 列表文字硬编码 ARGB 导致深浅色切换后颜色冻住

### 现象

系统切换深色 / 浅色模式后，小部件卡片背景和顶部日期正常跟随变化，但 `ListView` 里的事件文字颜色偶尔停留在切换前的模式。

### 根因

`CalendarWidgetService.getViewAt()` 曾通过 `ContextCompat.getColor(applicationContext, R.color.xxx)` 把颜色资源解析为固定的 ARGB 整数，再调用 `RemoteViews.setTextColor(viewId, int)` 写入。该操作会覆盖 XML 中的 `@color/...` 资源引用，导致桌面重绘深浅色时无法重新解析颜色。

### 解法

在 API 31+（Android 12 及以上）改用 `RemoteViews.setColorStateList(viewId, "setTextColor", colorRes)` 传递颜色资源 ID，由桌面按当前深浅色配置动态解析，同时每次绑定显式覆盖以防止 `ListView` 视图复用串色；API 26–30 保留 `setTextColor` 兼容分支。

### 预防

在 `RemoteViews` 中修改需要跟随深浅色切换的文字颜色时，API 31+ 优先传递 `@ColorRes` 资源 ID，避免提前解析成固定 ARGB 整数。

---

## 17. 日历数据未变时，今日日程「进行中 / 已结束」状态不更新

### 现象

今天的定时日程跨过开始或结束时间后，若期间日历库没有增删改，即使触发了 30 分钟周期刷新或手动点击顶部日期刷新，事件仍停留在旧的「进行中」高亮或未弱化状态。

### 根因

`AgendaSnapshot` 过去只记录日程数据本身，`WidgetRefresher.refresh()` 仅以 `snapshot != previous` 决定是否调用 `notifyAppWidgetViewDataChanged()`；数据未变时不会重绑 `ListView`，也不会重跑 `getViewAt()`。

### 解法

1. 抽出 `CalendarRepository.temporalState()` 作为统一状态源，并在 `AgendaSnapshot` 中纳入 `temporalSignature`（今天定时日程的时间状态签名）与 `zoneId`（当前时区）；
2. 数据指纹不变但今日日程跨越开始/结束时间或切换时区时，`snapshot != previous` 为 `true`，自动触发列表重绑；
3. 手动刷新（`ACTION_REFRESH`）额外传递 `forceList = true`，确保用户主动点刷新时必定重绑列表。

### 预防

凡是在 `getViewAt()` 里依赖「当前时间 / 当前时区」计算展示状态的字段，都要纳入快照变更判定，避免被数据级增量缓存误跳过。

---

## 18. 自定义签名配置无法自动生成 Keystore 与跨机覆盖安装签名冲突

### 现象

1. 在全新电脑上首次运行 `./gradlew :app:assembleDebug` 报错找不到 `~/.android/debug.keystore`；
2. 用不同环境（例如云端容器与本机 PC）打出的 APK 覆盖安装到手机时，提示安装包无法解析或 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`。

### 根因

1. 曾在 `app/build.gradle.kts` 中新建自定义 `signingConfigs.create("debugConfig")` 并手动指向 `~/.android/debug.keystore`；与 AGP 内置 `debug` 签名配置不同，自定义 `signingConfig` 不会自动创建缺失的 keystore；
2. 不同机器自动生成的 `debug.keystore` 证书指纹不同，Android 禁止不同签名的 APK 直接覆盖安装。

### 解法

1. 改为仅在仓库根目录存在 `debug.keystore` 时覆写 AGP 内置的 `signingConfigs.getByName("debug")`，否则完全交由 AGP 使用默认的 `~/.android/debug.keystore`（缺失时自动生成）；
2. 日常开发统一在本机固定使用同一份 keystore 构建并 `adb install -r`；若确需更换签名，先删除桌面小部件再卸载重装（见第 1 条）。

### 预防

不要用自定义 `signingConfig` 硬编码指向 `~/.android/debug.keystore`；需要复用默认调试签名时直接配置内置的 `debug` signingConfig。

---

## 19. `MainActivity` 权限回调重复重建视图与 `WindowInsets` 漏派发

### 现象

1. 权限弹窗关闭瞬间 `MainActivity` 连续执行两次 `setContentView()`，页面闪烁且每次切回应用都会丢失滚动位置；
2. 二次 `setContentView()` 动态创建的根视图上绑定 `setOnApplyWindowInsetsListener` 后，部分系统下未再次派发 insets，导致标题贴近或被状态栏遮挡。

### 根因

1. `onRequestPermissionsResult()` 主动调用了 `show()`，紧接着系统立刻回调 `onResume()` 又调用了一次 `show()`；
2. 动态替换视图后未调用 `ViewCompat.requestApplyInsets(root)` 主动请求派发当前窗口 Insets。

### 解法

1. 在 `MainActivity` 中记录已渲染权限态 `renderedGranted`，`show(granted)` 在状态未变时直接返回，保留滚动位置；
2. 移除 `onRequestPermissionsResult()` 里的 `show()` 调用，交由随后的 `onResume()` 统一刷新；当从系统设置页更改权限返回时，`onResume()` 检测到权限变化也会同步触发 `ACTION_REFRESH`；
3. 在 `setContentView(scroll)` 后立即调用 `ViewCompat.requestApplyInsets(root)`。

### 预防

不要在 `onRequestPermissionsResult()` 与 `onResume()` 同时无条件重建整棵视图树；每次动态创建并挂载依赖 Insets 的根视图后都应显式触发 `requestApplyInsets`。
