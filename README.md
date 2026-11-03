# 日程小部件（MiCalendarWidget）

一个可安装到小米手机上的桌面日程小部件。使用标准 Android API 实现：

`AppWidgetProvider` + `RemoteViews` + `RemoteViewsService`，数据来自 Android `Calendar Provider`。

不依赖华为 HMS / Framework，也不替换小米系统日历。

---

## 运行环境

| 项目 | 值 |
|---|---|
| 目标设备 | Xiaomi 15，Android 16（SDK 36），HyperOS 3 |
| compileSdk / targetSdk | 35 / 35 |
| minSdk | 26（Android 8.0） |
| 语言 | Kotlin |
| 构建 | Gradle 8.14.1 + Java 17 |
| 系统日历 | `com.android.calendar` 17.10.9.0 |
| 日历入口 | `com.android.calendar/.homepage.AllInOneActivity` |

---

## 功能

- 浅色半透明玻璃卡片、深色文字、右上角 `＋`
- 按天分组：**今天**直接接在头部下方；之后有日程的天用「细分割线 + 日期小标题」
- 今天没有日程时显示 `今天没有日程`
- 每个事件一行：左侧两行时间（开始 / 结束）+ 3dp 事件色竖条 + 标题
- 全天事件显示 `全天`，并排在当天定时事件之前
- 内容超出卡片高度时可滚动，右侧常显 3dp 滚动条
- `＋` 直接打开澎湃 OS 日历首页，不出现「笔记 / Google」选择框
- 点击事件行打开日历并定位到该事件当天
- 点击顶部日期区域立即刷新
- 日历数据变更后自动刷新（后台，无需回到桌面）

---

## 数据窗口规则

```
今天（无论有没有日程）
  + 之后最近 2 个「有日程」的天
  + 向后最多扫描 30 天
  + 最多 200 条事件
```

具体规则：

| 规则 | 说明 |
|---|---|
| 今天 | 永远显示。没有日程时插入一行 `今天没有日程` |
| 未来天 | 只显示「有日程」的天，空天直接跳过 |
| 窗口边界 | 最后一个显示日的日期记为 `windowEnd`，用于增量比对 |
| 全天事件 | 按**本地时区**归属日期 |
| 跨夜定时事件 | 开始时间早于今天的，归到今天 |
| 已取消事件 | 过滤 |
| 隐藏日历 | 只读取 `CALENDAR_VISIBLE = 1` 的日历；如果该查询失败或返回空集合，则不做过滤 |
| 排序 | 日期升序 → 全天优先 → 开始时间升序 |
| 颜色 | `eventColor` → `calendarColor` → 默认蓝 |

---

## 刷新机制

### 三条触发源

| 触发源 | 入口 | 作用范围 |
|---|---|---|
| 日历数据变更广播 `PROVIDER_CHANGED` | `CalendarWidgetProvider` | 进程活着时立即刷新 |
| JobScheduler 内容变化触发 | `CalendarJobService` | 进程被 MIUI 冻结时也能唤醒 |
| 系统周期 `APPWIDGET_UPDATE`（30 分钟） | `CalendarWidgetProvider.onUpdate()` | 兜底 |

另外还会监听 `TIME_SET` / `TIMEZONE_CHANGED` / `DATE_CHANGED`，以及自定义的 `ACTION_REFRESH`。

> **为什么需要 JobScheduler：** MIUI 的 Greezer 会直接丢弃发给「已缓存进程」的
> `PROVIDER_CHANGED` 广播（日志 `Greezer Denial`）。系统日历组件是系统应用，
> 不受影响；第三方应用只能靠 JobScheduler 这类由 `system_server` 调度的机制。

### 完整链路

```
日历写库
  ├─ 广播路径（进程活着）
  │    PROVIDER_CHANGED → onReceive → WidgetRefresher.request(fullRoot=false)
  │
  └─ 任务路径（进程被冻结）
       内容变化 → JobScheduler → CalendarJobService
       → WidgetRefresher.request(fullRoot=false)

WidgetRefresher（单线程队列，40ms 合并窗口）
  ├─ fullRoot=false：增量刷新
  │    ├─ 只查 [today, windowEnd]
  │    ├─ 指纹不变 → 什么都不做（0 次桌面重绘）
  │    └─ 指纹变了 → 重建列表 + notifyAppWidgetViewDataChanged
  │
  └─ fullRoot=true：容器 + 数据
       ├─ 全量重建快照
       ├─ updateAppWidget（日期、加号、adapter 指令）
       └─ 数据有变化时 notifyAppWidgetViewDataChanged
```

### 增量判定

缓存里保存 `[today, windowEnd]` 内所有实例的指纹：

```
EVENT_ID | 标题 | 开始 | 结束 | 颜色 | 全天
```

每次数据变更只查这一段并比对：指纹相同就完全不刷新。这样「修改窗口外的日程」不会引起任何桌面重绘。

### 缓存

`AgendaCache` 是进程内缓存：

- 刷新时先查好数据放进缓存，桌面绑定 `CalendarWidgetService` 时直接命中；
- 缓存超过 3 秒（`FRESH_MS`）就当不可信，绑定阶段会做一次增量校验，保证不显示旧数据；
- 只放内存、不落盘：进程被回收时最坏情况是回到「绑定时再查」。

### 刷新日志

唯一需要关注的日志 tag 是 `CalendarWidget`：

```
I/CalendarWidget: refresh src=data changed=false days=3 end=2026-11-08 wide=false
I/CalendarWidget: refresh src=container changed=true days=3 end=2026-11-08 wide=false
I/CalendarWidget: calendar component=ComponentInfo{com.android.calendar/com.android.calendar.homepage.AllInOneActivity} (explicit)
```

| 字段 | 含义 |
|---|---|
| `src` | `data` = 只刷列表；`container` = 容器 + 列表 |
| `changed` | 显示内容是否真的变了；`false` 时不会触发桌面重绘 |
| `days` | 当前显示的天数（今天 + 最多 2 个未来天） |
| `end` | `windowEnd` |
| `wide` | 30 天内不足 2 个有日程的天，任何变更都会全量重算 |

---

## 目录结构

```
app/src/main/
├── AndroidManifest.xml                    权限、组件、包可见性 <queries>
├── java/com/example/micalendarwidget/
│   ├── CalendarWidgetProvider.kt          广播入口（APPWIDGET_UPDATE / PROVIDER_CHANGED / 时间变更）
│   ├── WidgetRefresher.kt                 刷新队列 + 增量刷新 + RemoteViews 组装
│   ├── CalendarWidgetService.kt           ListView 的 RemoteViewsFactory，负责行渲染
│   ├── CalendarRepository.kt              数据窗口、增量比对、Calendar Provider 查询
│   ├── AgendaCache.kt                     进程内快照缓存（含 3 秒新鲜度）
│   ├── CalendarLauncher.kt                日历组件解析与日期 Uri
│   ├── WidgetJob.kt                       JobScheduler 注册（内容变化触发）
│   ├── CalendarJobService.kt              内容变化时被系统拉起
│   ├── BootReceiver.kt                    开机 / 覆盖安装后重新注册任务
│   └── MainActivity.kt                    权限申请、手动刷新入口
└── res/
    ├── layout/widget_calendar.xml         卡片根布局（头部 + ListView + 权限提示）
    ├── layout/widget_event_row.xml        事件行（两行时间 + 竖条 + 标题）
    ├── layout/widget_day_header.xml       天标题（分割线 + 日期）
    ├── layout/widget_empty_state.xml      `今天没有日程`
    ├── drawable/widget_background.xml     浅色半透明圆角 + 1dp 边框
    ├── drawable/widget_scrollbar.xml      3dp 滚动条
    ├── drawable/event_time_background.xml 时间列背景
    ├── values/colors.xml                  配色
    ├── values/styles.xml                  主题
    └── xml/calendar_widget_info.xml       尺寸与 30 分钟更新周期
```

---

## 构建与安装

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=/home/ben/Android/Sdk
export GRADLE_USER_HOME=/tmp/opencode/gradle-home

/opt/gradle/gradle-8.14.1/bin/gradle :app:assembleDebug --no-daemon --console=plain

cp app/build/outputs/apk/debug/app-debug.apk outputs/MiCalendarWidget-debug.apk
/home/ben/Android/Sdk/platform-tools/adb install -r outputs/MiCalendarWidget-debug.apk
```

**务必使用 `install -r` 覆盖安装，不要卸载重装。** 卸载会让 APK 路径变化，MIUI 桌面可能继续按旧路径加载资源，表现为「载入窗口小部件时出现问题」（详见 `docs/TROUBLESHOOTING.md` 第 1 条）。

首次使用：

1. 打开应用，授予日历权限；
2. 回到桌面长按空白处 → 小部件 → 添加「日程小部件」。

---

## 权限

| 权限 | 用途 |
|---|---|
| `android.permission.READ_CALENDAR` | 读取日程（必需） |
| `android.permission.WRITE_CALENDAR` | 已声明，当前版本不写入，留给后续「添加日程」 |
| `android.permission.RECEIVE_BOOT_COMPLETED` | 开机后重新注册 JobScheduler 任务 |

`AndroidManifest.xml` 里的 `<queries>` 是 Android 11+ 的包可见性声明。缺少它会导致 `getActivityInfo(com.android.calendar)` 抛异常，「打开日历」回退到本应用自己的 Activity。

---

## 已知限制

- **MIUI Greezer**：缓存进程收不到日历广播，只能靠 JobScheduler 兜底，延迟约 1–5 秒。
- **屏幕熄灭时 Job 会被推迟**：点亮屏幕 / 回到桌面时，绑定阶段会做一次增量校验，数据仍然正确。
- **进程被杀后的第一次刷新**：缓存为空，会做一次全量重建并重绘一次，之后恢复增量。
- **小部件集合没有「只更新某一行」的 API**：只能选择「完全刷新」或「只刷列表不刷容器」。
- **桌面缓存 APK 路径**：卸载重装后可能需要重启一次桌面。

---

## 相关文档

| 文档 | 内容 |
|---|---|
| [`docs/TEST-CASES.md`](docs/TEST-CASES.md) | 测试用例：前置条件、步骤、期望结果 |
| [`docs/TEST-METHODS.md`](docs/TEST-METHODS.md) | 测试方法：环境准备、观测命令、数据造数与清理 |
| [`docs/ANDROID-CHEATSHEET.md`](docs/ANDROID-CHEATSHEET.md) | 面向零 Android 经验的命令速查与概念对照 |
| [`docs/TROUBLESHOOTING.md`](docs/TROUBLESHOOTING.md) | 本次开发踩过的坑：现象、日志、根因、解法 |
