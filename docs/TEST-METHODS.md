# 测试方法

本文只描述**怎么执行、怎么观测、怎么造数和清理**。
测试场景与期望结果见 [`TEST-CASES.md`](TEST-CASES.md)。

---

## 0. 环境准备

以下环境变量中的路径与设备号为示例，请按本机环境替换：

```bash
export ADB=${ANDROID_HOME:-/home/ben/Android/Sdk}/platform-tools/adb
export PKG=com.example.micalendarwidget

$ADB devices
# 期望：输出已连接设备序列号且状态为 device（例如 8766dea	device）
```

约定：

- 所有命令在仓库根目录执行；
- `$PKG` 指本应用包名 `com.example.micalendarwidget`；
- 时间相关命令使用宿主机 GNU `date`（`date -d`），不要用 BusyBox。

构建与安装（使用仓库自带 Gradle 9.3.1 Wrapper）：

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=/home/ben/Android/Sdk
export GRADLE_USER_HOME=/tmp/MiCalendarWidget/gradle-home

# Debug 包
./gradlew :app:assembleDebug --no-daemon --console=plain
$ADB install -r app/build/outputs/apk/debug/app-debug.apk

# Release 包（验证 R8 混淆与资源压缩）
./gradlew :app:assembleRelease --no-daemon --console=plain
$ADB install -r app/build/outputs/apk/release/app-release.apk
```

> 只允许 `install -r`。卸载重装会改变 APK 路径，可能触发桌面资源缓存问题（见 `TROUBLESHOOTING.md` 第 1 条）。
> 仓库的 `.gitignore` 已忽略 `outputs/` 目录，不再依赖手动拷贝 `outputs/MiCalendarWidget-debug.apk`。

---

## TM-1 日志观测（最常用）

```bash
# 实时跟踪
$ADB logcat -s CalendarWidget

# 抓取历史
$ADB logcat -d -v time | grep "CalendarWidget"
```

正常输出示例：

```
I/CalendarWidget(24295): refresh src=data changed=false forceList=false days=3 end=2026-11-08 wide=false
I/CalendarWidget(24295): refresh src=container changed=true forceList=true days=3 end=2026-11-08 wide=false
I/CalendarWidget(24295): calendar component=ComponentInfo{com.android.calendar/com.android.calendar.homepage.AllInOneActivity} (explicit)
```

判读：

| 字段 | 含义 |
|---|---|
| `src=data` | 只刷新列表（数据变更路径） |
| `src=container` | 容器 + 列表（日期/时区/手动/周期路径） |
| `changed=false` | 数据、时区与今日时间状态均未变（当 `forceList=false` 时**不会**触发桌面重绘） |
| `changed=true` | 会调用 `notifyAppWidgetViewDataChanged` |
| `forceList=true` | 手动刷新强制重绑列表（`ACTION_REFRESH`） |
| `days` / `end` | 当前窗口天数与最后一天 |
| `wide=true` | 30 天内不足 2 个有日程的天，每次都会全量重算 |

技巧：

```bash
# 只看最近一次
$ADB logcat -d -v time | grep "CalendarWidget" | tail -1

# 清空后重新观察
$ADB logcat -c
```

---

## TM-2 小部件状态观测

```bash
$ADB shell dumpsys appwidget | grep -B2 -A6 "micalendarwidget"
```

关注点：

- `id=`：小部件实例 id（本文示例为 14，实际可能不同）
- `host=... pkg=com.miui.home`：宿主是桌面
- `views=android.widget.RemoteViews@...`：容器已下发
- `isZombie=false`

同时检查桌面侧异常：

```bash
$ADB logcat -d -v time | grep -iE "Error inflating|InflateException|Resources\\\$NotFoundException|widget load error"
```

期望：**无输出**。

---

## TM-3 手动刷新（绕过 Greezer）

```bash
$ADB shell am broadcast \
  -a com.example.micalendarwidget.ACTION_REFRESH \
  -n $PKG/.CalendarWidgetProvider
```

期望：

```
Broadcasting: ... cmp=com.example.micalendarwidget/.CalendarWidgetProvider
Broadcast completed: result=0
```

随后 1 秒内应出现 `refresh src=container ... forceList=true ...`。

> 这是自定义广播，已从公开 `<intent-filter>` 移除，**必须**带 `-n $PKG/.CalendarWidgetProvider` 显式发送；仅用于手动验证，**不能**用来证明 `PROVIDER_CHANGED` 过滤器是否生效（见 TM-6 的注意事项）。

---

## TM-4 桌面容器重绘计数

用于辅助验证「窗口外修改不重绘」。

```bash
$ADB logcat -c
# ...执行变更操作...
$ADB logcat -d -v time | grep -c "updateAppWidgetInstanceLocked.*micalendarwidget"
```

判读：

| 结果 | 含义 |
|---|---|
| `0` | 没有重绘容器（`updateAppWidget` 未被调用） |
| `1` | 只更新了一次容器 |
| `>=2` | 容器被重复下发，需要检查是否有多条触发源叠加 |

> 注意：数据变更路径（`fullRoot=false`）本身**不会**调用 `updateAppWidget()`，因此 `updateAppWidgetInstanceLocked` 为 `0` 只能证明容器未重绘；要确认**列表也未重绑**，必须同时在 TM-1 日志中核对 `changed=false forceList=false`。

---

## TM-5 JobScheduler 状态观测

```bash
$ADB shell dumpsys jobscheduler | grep -A22 "JOB #.*CalendarJobService"
```

关注点：

```
JobInfo:
  Trigger content URIs:
    1 content://com.android.calendar
  Trigger update delay: 0
  Trigger max delay: +1s0ms
Satisfied constraints: ... CONTENT_TRIGGER ...
Tracking: CONTENT QUOTA
```

执行历史：

```bash
$ADB shell dumpsys jobscheduler | grep -E "START|STOP" | grep -i micalendar
```

期望：每次日历变更后出现一对 `START` / `STOP`。

> 内容触发任务是**一次性**的：执行完会被系统移除，需要应用重新注册。
> 如果桌面上仍有小部件但只看到一次 `START` 之后再也没有，说明重新注册失败。
> 反之，移除桌面上最后一个小部件后，该命令应无输出（计数为 `0`），证明 `onDisabled()` 已正确取消任务。

---

## TM-6 广播投递观测

```bash
$ADB shell dumpsys activity broadcasts > /tmp/MiCalendarWidget/broadcasts.txt
grep -A60 "PROVIDER_CHANGED dat=content://com.android.calendar" /tmp/MiCalendarWidget/broadcasts.txt
```

看接收者列表里有没有：

```
name=com.example.micalendarwidget.CalendarWidgetProvider
packageName=com.example.micalendarwidget
```

判读：

| 日志 | 含义 |
|---|---|
| `DELIVERED` | 广播已投递 |
| `SKIPPED ... Greezer Denial` | MIUI 因为进程处于 cached 状态丢弃了广播（正常现象，靠 JobScheduler 兜底） |
| 接收者列表里根本没有我们 | Manifest 过滤器不匹配（检查 `<data>`） |

注意事项：

```bash
# 这条命令发出的广播没有 FLAG_RECEIVER_INCLUDE_BACKGROUND，
# 系统会跳过 manifest receiver，不能用来验证过滤器是否生效。
$ADB shell am broadcast -a android.intent.action.PROVIDER_CHANGED \
  -d content://com.android.calendar
```

只有日历 Provider 自己发出的真实广播才有参考价值。

---

## TM-7 包可见性观测

```bash
$ADB shell dumpsys package $PKG | grep -A8 "^Queries:"
```

期望：

```
Queries:
  queries via package name:
    com.example.micalendarwidget:
      com.android.calendar
```

如果这里为空，`CalendarLauncher` 会回退到 `MainActivity`。此时查看日志：

```
W/CalendarWidget: no calendar app visible, falling back to MainActivity
D/CalendarWidget: calendar candidate ComponentInfo{com.android.calendar/...} not visible: NameNotFoundException
```

---

## TM-8 日历数据准备与清理（会修改手机数据）

> 默认的只读验证不需要这一步。需要造数时，**必须记录 id 并及时清理**。

### 8.1 查可用日历

```bash
$ADB shell content query \
  --uri content://com.android.calendar/calendars \
  --projection _id:calendar_displayName:calendar_color
```

取一个可见日历的 `_id`（示例用 `1`）。

### 8.2 插入定时事件

```bash
START=$(date -d '2029-01-01 12:00' +%s)000
END=$(date -d '2029-01-01 13:00' +%s)000

$ADB shell "content insert --uri content://com.android.calendar/events \
  --bind calendar_id:i:1 \
  --bind title:s:__test_timed__ \
  --bind dtstart:l:$START \
  --bind dtend:l:$END \
  --bind eventTimezone:s:Asia/Shanghai \
  --bind allDay:i:0"
```

### 8.3 插入全天事件

```bash
# 全天事件的时间按 UTC 零点计算
START=$(date -u -d '2029-01-02 00:00' +%s)000
END=$(date -u -d '2029-01-03 00:00' +%s)000

$ADB shell "content insert --uri content://com.android.calendar/events \
  --bind calendar_id:i:1 \
  --bind title:s:__test_allday__ \
  --bind dtstart:l:$START \
  --bind dtend:l:$END \
  --bind eventTimezone:s:UTC \
  --bind allDay:i:1"
```

### 8.4 按标题查找 id

```bash
$ADB shell content query \
  --uri content://com.android.calendar/events \
  --projection _id:title 2>/dev/null | grep "__test_"
```

### 8.5 删除

```bash
$ADB shell content delete \
  --uri content://com.android.calendar/events/<ID>
```

### 8.6 清理检查（每次测试结束都要做）

```bash
$ADB shell content query \
  --uri content://com.android.calendar/events \
  --projection _id:title 2>/dev/null \
  | grep -iE "__test_|__job_test|__greezer_test|__window_outside" \
  || echo "无残留"
```

建议标题统一使用 `__test_` 前缀，方便 grep 清理。

---

## TM-9 进程状态与模拟

### 9.1 查看进程状态

```bash
$ADB shell ps -A | grep micalendarwidget

$ADB shell dumpsys activity processes \
  | grep -A4 "ProcessRecord.*com.example.micalendarwidget"
```

关注 `curProcState`：19 左右表示 cached（容易被 Greezer 拦截）。

### 9.2 让进程进入 cached

打开日历 App 或任意其它应用，等待 30–60 秒：

```bash
$ADB shell am start -n com.android.calendar/.homepage.AllInOneActivity
sleep 60
```

### 9.3 模拟进程被杀

```bash
$ADB shell am kill $PKG
$ADB shell ps -A | grep micalendarwidget   # 期望：无输出
```

> `am kill` 只会杀后台进程。应用在前台时无效，先按 Home 键。

---

## TM-10 覆盖安装

```bash
$ADB install -r app/build/outputs/apk/debug/app-debug.apk
# 或验收 release 包：
# $ADB install -r app/build/outputs/apk/release/app-release.apk
```

验证点：

```bash
$ADB shell dumpsys package $PKG | grep -E "firstInstallTime|lastUpdateTime"
```

`firstInstallTime` 保持不变 = 确实是覆盖安装。

安装后检查：

```bash
$ADB logcat -d -v time | grep -E "MY_PACKAGE_REPLACED|Error inflating|Resources\\\$NotFoundException"
```

---

## TM-11 重启桌面 / 重启设备

### 11.1 只重启桌面

```bash
$ADB shell am force-stop com.miui.home
$ADB shell input keyevent KEYCODE_HOME
sleep 5
```

期望：小部件正常加载，日志无 `InflateException`。

### 11.2 重启设备

```bash
$ADB reboot
$ADB wait-for-device
```

解锁后检查：

```bash
$ADB logcat -d -v time | grep "boot receiver action"
$ADB shell dumpsys jobscheduler | grep -c "JOB #.*CalendarJobService"
```

期望：`boot receiver action=android.intent.action.BOOT_COMPLETED`，Job 计数 ≥ 1。

---

## TM-12 屏幕状态

```bash
# 查看
$ADB shell dumpsys power | grep "mWakefulness="

# 点亮 / 熄灭
$ADB shell input keyevent KEYCODE_WAKEUP
$ADB shell input keyevent KEYCODE_SLEEP
```

用途：验证 TC-R7（息屏期间变更）与 Job 在息屏时被推迟的行为。

---

## TM-13 深浅色模式快速切换

用于验证 TC-D10（`values-night` 配色与 API 31+ `RemoteViews.setColorStateList` 动态适配）。

```bash
# 强制切换为深色模式
$ADB shell cmd uimode night yes

# 强制切换为浅色模式
$ADB shell cmd uimode night no

# 恢复系统自动模式
$ADB shell cmd uimode night auto
```

观测要点：切换后不重启桌面、不手动点刷新，直接观察桌面小部件头部与列表事件文字颜色是否立即同步切换，再打开 `MainActivity` 核对系统状态栏/导航栏图标配色。

---

## 附：一次完整回归的最短路径

```bash
export ADB=${ANDROID_HOME:-/home/ben/Android/Sdk}/platform-tools/adb
export PKG=com.example.micalendarwidget

# 1) 构建并覆盖安装
./gradlew :app:assembleDebug --no-daemon --console=plain
$ADB install -r app/build/outputs/apk/debug/app-debug.apk

# 2) 清日志
$ADB logcat -c

# 3) 手动刷新，确认基础链路（应看到 forceList=true）
$ADB shell am broadcast -a com.example.micalendarwidget.ACTION_REFRESH -n $PKG/.CalendarWidgetProvider
sleep 2
$ADB logcat -d -v time | grep "CalendarWidget"

# 4) 确认组件解析正确
$ADB logcat -d -v time | grep "calendar component"

# 5) 确认 Job 已注册
$ADB shell dumpsys jobscheduler | grep -c "JOB #.*CalendarJobService"

# 6) 确认包可见性
$ADB shell dumpsys package $PKG | grep -A6 "^Queries:"

# 7) 确认无渲染异常
$ADB logcat -d -v time | grep -iE "InflateException|Resources\\\$NotFoundException" || echo "OK"
```
